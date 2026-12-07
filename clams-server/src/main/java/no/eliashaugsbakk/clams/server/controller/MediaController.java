package no.eliashaugsbakk.clams.server.controller;

import io.javalin.http.Context;
import io.javalin.http.UploadedFile;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import no.eliashaugsbakk.clams.server.config.AppConfig;
import no.eliashaugsbakk.clams.server.model.ImageMetaData;
import no.eliashaugsbakk.clams.server.model.MediaFormat;
import no.eliashaugsbakk.clams.server.repository.MediaRepo;
import no.eliashaugsbakk.clams.server.repository.PostsRepo;
import no.eliashaugsbakk.clams.server.utils.ErrorResponses;
import org.apache.commons.imaging.ImageInfo;
import org.apache.commons.imaging.Imaging;

// BEGIN LLM EDIT: Documented the public image URL behavior change.
/**
 * Media upload and retrieval controller.
 *
 * <p>Disclaimer: The following change was written by an LLM: successful image uploads now return
 * a public {@code /media/{uuid}} URL instead of the authenticated API URL.</p>
 */
// END LLM EDIT
public class MediaController {
  // BEGIN LLM EDIT: Add advisory and hard upload-size thresholds for image safety.
  private static final long IMAGE_WARNING_BYTES = 5L * 1024 * 1024;
  private static final long IMAGE_MAX_BYTES = 20L * 1024 * 1024;
  private static final long REQUEST_MAX_BYTES = 22L * 1024 * 1024;
  private static final int UPLOAD_BUFFER_BYTES = 64 * 1024;
  // END LLM EDIT

  private final MediaRepo mediaRepo;
  private final PostsRepo postsRepo;
  private final AppConfig appConfig;

  public MediaController(MediaRepo mediaRepo, PostsRepo postsRepo, AppConfig appConfig) {
    this.mediaRepo = mediaRepo;
    this.postsRepo = postsRepo;
    this.appConfig = appConfig;
  }

  // BEGIN LLM EDIT: Return complete upload metadata for CLI confirmation and image reuse.
  public record ImageUploadResponse(UUID uuid, String url, String originalFilename,
                                    String contentType, String timeUploaded) {
  }
  // END LLM EDIT

  public void handlePostMedia(Context ctx) {
    String contentLength = ctx.header("Content-Length");
    if (contentLength != null) {
      try {
        if (Long.parseLong(contentLength) > REQUEST_MAX_BYTES) {
          ErrorResponses.payloadTooLarge(ctx, "Image requests must be no larger than 20 MiB.");
          return;
        }
      } catch (NumberFormatException ignored) {
        // The bounded stream below remains the authoritative limit.
      }
    }

    UploadedFile file = ctx.uploadedFile("image");
    if (file == null) {
      ErrorResponses.badRequest(ctx, "Missing image file payload.");
      return;
    }

    Path mediaDirectory = Path.of(appConfig.getStorageLocation(), "images");
    try {
      Files.createDirectories(mediaDirectory);
      Path temporaryFile = Files.createTempFile(mediaDirectory, ".upload-", ".tmp");
      try {
        long imageSize;
        try (InputStream input = file.content();
             OutputStream output = Files.newOutputStream(temporaryFile)) {
          imageSize = copyAtMost(input, output, IMAGE_MAX_BYTES);
        }

        if (imageSize > IMAGE_WARNING_BYTES) {
          ctx.header("X-Clams-Warning",
              "Image is larger than 5 MiB; consider compressing it when practical.");
        }

        MediaFormat format;
        try (InputStream imageStream = Files.newInputStream(temporaryFile)) {
          ImageInfo info = Imaging.getImageInfo(imageStream, file.filename());
          var detectedFormat = MediaFormat.fromImageFormat(info.getFormat());

          if (detectedFormat.isEmpty()) {
            ErrorResponses.unsupportedMediaType(ctx, "Unsupported image format.");
            return;
          }

          format = detectedFormat.get();
          if (info.getWidth() > 2000 || info.getHeight() > 2000) {
            ErrorResponses.badRequest(ctx, "Image dimensions are too large: max allowed 2000x2000");
            return;
          }
        }

        // BEGIN LLM EDIT: Use one timestamp for both persisted metadata and the upload response.
        Instant uploadedAt = Instant.now();
        UUID generatedUuid = saveToStorage(temporaryFile, file.filename(), format, uploadedAt);
        // END LLM EDIT

        // BEGIN LLM EDIT: Return the public image route and stored metadata in one response.
        ctx.status(201).json(new ImageUploadResponse(
            generatedUuid,
            "/media/" + generatedUuid,
            file.filename(),
            format.mimeType(),
            uploadedAt.toString()));
        // END LLM EDIT
      } finally {
        Files.deleteIfExists(temporaryFile);
      }
    } catch (PayloadTooLargeException e) {
      ErrorResponses.payloadTooLarge(ctx, "Images must be no larger than 20 MiB.");
    } catch (StorageFailureException e) {
      ErrorResponses.serverError(ctx, "The image could not be stored.");
    } catch (IOException e) {
      ErrorResponses.serverError(ctx, "The image could not be read.");
    } catch (Exception e) {
      ErrorResponses.badRequest(ctx, "Corrupted or invalid image data.");
    }
  }

  // BEGIN LLM EDIT: Bound upload memory and size while copying the request stream to disk.
  static long copyAtMost(
      InputStream input, OutputStream output, long maximumBytes) throws IOException {
    byte[] buffer = new byte[UPLOAD_BUFFER_BYTES];
    long total = 0;
    int read;
    while ((read = input.read(buffer)) != -1) {
      if (read > maximumBytes - total) {
        throw new PayloadTooLargeException();
      }
      output.write(buffer, 0, read);
      total += read;
    }
    return total;
  }

  private static final class PayloadTooLargeException extends IOException {
  }
  // END LLM EDIT

  private UUID saveToStorage(
      Path temporaryFile, String originalFilename, MediaFormat format, Instant uploadedAt)
      throws IOException {
    UUID uuid = UUID.randomUUID();
    Path path = Path.of(
        appConfig.getStorageLocation(), "images", uuid + "." + format.fileExtension());
    try {
      Files.move(temporaryFile, path, StandardCopyOption.ATOMIC_MOVE);
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(temporaryFile, path);
    }

    try {
      mediaRepo.addImage(new ImageMetaData(
          uuid, originalFilename, format.mimeType(), uploadedAt));
      return uuid;
    } catch (Exception e) {
      Files.deleteIfExists(path);
      throw new StorageFailureException("Failed to store image", e);
    }
  }

  private static final class StorageFailureException extends RuntimeException {
    private StorageFailureException(String message, Throwable cause) {
      super(message, cause);
    }
  }

  public void handleGetMedia(Context ctx) {
    String uuidStr = ctx.pathParam("uuid");
    UUID uuid;

    try {
      uuid = UUID.fromString(uuidStr);
    } catch (IllegalArgumentException e) {
      ErrorResponses.badRequest(ctx, "Invalid UUID format.");
      return;
    }

    if (mediaRepo.getImage(uuid).isEmpty()) {
      ErrorResponses.notFound(ctx, "Image not found.");
      return;
    }

    MediaFormat format = MediaFormat.JPEG;
    Path path = Path.of(
        appConfig.getStorageLocation(), "images", uuid + "." + format.fileExtension());

    if (Files.exists(path)) {
      ctx.contentType(format.mimeType());

      try {
        ctx.result(Files.newInputStream(path));
      } catch (IOException e) {
        ErrorResponses.serverError(ctx, "Error reading image file.");
      }
    } else {
      ErrorResponses.notFound(ctx, "Image file missing from storage.");
    }
  }

  public record ImageResponse(UUID uuid, String originalFilename, String contentType,
                              String timeUploaded) {
  }


  public void handleGetMediaIndex(Context ctx) {
    List<ImageMetaData> metaDataList = mediaRepo.getAllImagesMetaData();

    List<ImageResponse> responseList = metaDataList.stream().map(
        meta -> new ImageResponse(meta.uuid(), meta.originalFilename(), meta.contentType(),
            meta.timeUploaded().toString())).toList();

    ctx.status(200).json(responseList);
  }

  public void handleDeleteMedia(Context ctx) {
    UUID uuid;
    try {
      uuid = UUID.fromString(ctx.pathParam("uuid"));
    } catch (IllegalArgumentException e) {
      ErrorResponses.badRequest(ctx, "Invalid UUID format.");
      return;
    }

    // BEGIN LLM EDIT: Refuse deletion when stored posts reference the public image URL.
    List<String> referencingPosts = postsRepo.findPostTitlesReferencing(uuid.toString());
    if (!referencingPosts.isEmpty()) {
      ErrorResponses.conflict(ctx, "Image is referenced by post(s): "
          + String.join(", ", referencingPosts) + ".");
      return;
    }
    // END LLM EDIT

    Path path = Path.of(
        appConfig.getStorageLocation(),
        "images",
        uuid + "." + MediaFormat.JPEG.fileExtension());
    if (mediaRepo.getImage(uuid).isEmpty()) {
      ErrorResponses.notFound(ctx, "Image not found.");
      return;
    }

    byte[] imageBytes = null;
    try {
      if (Files.exists(path)) {
        imageBytes = Files.readAllBytes(path);
        Files.delete(path);
      }
    } catch (IOException e) {
      ErrorResponses.serverError(ctx, "Failed to delete image file from storage.");
      return;
    }

    try {
      if (!mediaRepo.deleteImage(uuid)) {
        restoreImage(path, imageBytes);
        ErrorResponses.notFound(ctx, "Image not found.");
        return;
      }
    } catch (Exception e) {
      restoreImage(path, imageBytes);
      ErrorResponses.serverError(ctx, "Failed to delete image metadata from database.");
      return;
    }

    ctx.status(204);
  }

  // BEGIN LLM EDIT: Restore the file if metadata deletion fails after file removal.
  private static void restoreImage(Path path, byte[] imageBytes) {
    if (imageBytes == null) {
      return;
    }
    try {
      Files.write(path, imageBytes);
    } catch (IOException ignored) {
      // The original database record remains, so the failure is surfaced by the API response.
    }
  }
  // END LLM EDIT
}
