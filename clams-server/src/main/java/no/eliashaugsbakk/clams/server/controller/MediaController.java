package no.eliashaugsbakk.clams.server.controller;

import io.javalin.http.Context;
import io.javalin.http.UploadedFile;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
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
  // BEGIN LLM EDIT: Add per-format upload limits and the JPEG advisory threshold.
  private static final long IMAGE_WARNING_BYTES = 5L * 1024 * 1024;
  private static final long REQUEST_MAX_BYTES = MediaFormat.MP4.maxFileSizeBytes()
      + 2L * 1024 * 1024;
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
  public record MediaUploadResponse(UUID uuid, String url, String originalFilename,
                                    String contentType, String timeUploaded) {
  }
  // END LLM EDIT

  public void handlePostMedia(Context ctx) {
    String contentLength = ctx.header("Content-Length");
    if (contentLength != null) {
      try {
        if (Long.parseLong(contentLength) > REQUEST_MAX_BYTES) {
          ErrorResponses.payloadTooLarge(ctx, "Media requests must be no larger than 252 MiB.");
          return;
        }
      } catch (NumberFormatException ignored) {
        // The bounded stream below remains the authoritative limit.
      }
    }

    UploadedFile file = ctx.uploadedFile("image");
    if (file == null) {
      ErrorResponses.badRequest(ctx, "Missing media file payload.");
      return;
    }

    var fileFormat = MediaFormat.fromFilename(file.filename());
    if (fileFormat.isEmpty()) {
      ErrorResponses.unsupportedMediaType(ctx, "Unsupported media format.");
      return;
    }
    MediaFormat format = fileFormat.get();

    Path mediaDirectory = Path.of(appConfig.getStorageLocation(), "images");
    try {
      Files.createDirectories(mediaDirectory);
      Path temporaryFile = Files.createTempFile(mediaDirectory, ".upload-", ".tmp");
      try {
        long imageSize;
        try (InputStream input = file.content();
             OutputStream output = Files.newOutputStream(temporaryFile)) {
          imageSize = copyAtMost(input, output, format.maxFileSizeBytes());
        }

        if (format == MediaFormat.JPEG && imageSize > IMAGE_WARNING_BYTES) {
          ctx.header("X-Clams-Warning",
              "Image is larger than 5 MiB; consider compressing it when practical.");
        }

        if (format == MediaFormat.JPEG) {
          try (InputStream imageStream = Files.newInputStream(temporaryFile)) {
            ImageInfo info = Imaging.getImageInfo(imageStream, file.filename());
            var detectedFormat = MediaFormat.fromImageFormat(info.getFormat());
            if (detectedFormat.isEmpty() || detectedFormat.get() != format) {
              ErrorResponses.unsupportedMediaType(ctx, "Uploaded file is not a JPEG image.");
              return;
            }

            if (!jpegDimensionsWithinLimit(info.getWidth(), info.getHeight())) {
              ErrorResponses.badRequest(
                  ctx, "Image dimensions are too large: max allowed "
                      + MediaFormat.MAX_JPEG_DIMENSION_PIXELS + " pixels per dimension");
              return;
            }
          }
        } else if (format == MediaFormat.MP4 && !hasMp4FileTypeBox(temporaryFile)) {
          ErrorResponses.unsupportedMediaType(ctx, "Uploaded file is not an MP4 container.");
          return;
        }

        // BEGIN LLM EDIT: Use one timestamp for both persisted metadata and the upload response.
        Instant uploadedAt = Instant.now();
        UUID generatedUuid = saveToStorage(temporaryFile, file.filename(), format, uploadedAt);
        // END LLM EDIT

        // BEGIN LLM EDIT: Return the public media route and stored metadata in one response.
        ctx.status(201).json(new MediaUploadResponse(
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
      ErrorResponses.payloadTooLarge(
          ctx, "Media file exceeds the " + format.maxFileSizeBytes() / (1024 * 1024) + " MiB limit.");
    } catch (StorageFailureException e) {
      ErrorResponses.serverError(ctx, "The media file could not be stored.");
    } catch (IOException e) {
      ErrorResponses.serverError(ctx, "The media file could not be read.");
    } catch (Exception e) {
      ErrorResponses.badRequest(ctx, "Corrupted or invalid media file.");
    }
  }

  static boolean hasMp4FileTypeBox(Path path) throws IOException {
    long fileSize = Files.size(path);
    if (fileSize < 16) {
      return false;
    }

    try (InputStream input = Files.newInputStream(path)) {
      byte[] header = input.readNBytes(8);
      if (header.length != 8
          || !new String(header, 4, 4, StandardCharsets.US_ASCII).equals("ftyp")) {
        return false;
      }

      long boxSize = Integer.toUnsignedLong(ByteBuffer.wrap(header, 0, 4).getInt());
      if (boxSize == 1) {
        byte[] extendedSize = input.readNBytes(8);
        if (extendedSize.length != 8) {
          return false;
        }
        long largeBoxSize = ByteBuffer.wrap(extendedSize).getLong();
        return largeBoxSize >= 24 && largeBoxSize <= fileSize;
      }

      return boxSize >= 16 && boxSize <= fileSize;
    }
  }

  static boolean jpegDimensionsWithinLimit(int width, int height) {
    return width <= MediaFormat.MAX_JPEG_DIMENSION_PIXELS
        && height <= MediaFormat.MAX_JPEG_DIMENSION_PIXELS;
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
    moveFile(temporaryFile, path);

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

    var media = mediaRepo.getImage(uuid);
    if (media.isEmpty()) {
      ErrorResponses.notFound(ctx, "Media not found.");
      return;
    }

    MediaFormat format;
    if (media.get().contentType() == null) {
      format = MediaFormat.JPEG;
    } else {
      var storedFormat = MediaFormat.fromMimeType(media.get().contentType());
      if (storedFormat.isEmpty()) {
        ErrorResponses.serverError(ctx, "Stored media has an unsupported content type.");
        return;
      }
      format = storedFormat.get();
    }

    Path path = Path.of(
        appConfig.getStorageLocation(), "images", uuid + "." + format.fileExtension());

    if (Files.exists(path)) {
      try {
        InputStream input = Files.newInputStream(path);
        if (format.supportsByteRanges()) {
          ctx.writeSeekableStream(input, format.mimeType(), Files.size(path));
        } else {
          ctx.contentType(format.mimeType());
          ctx.result(input);
        }
      } catch (IOException e) {
        ErrorResponses.serverError(ctx, "Error reading media file.");
      }
    } else {
      ErrorResponses.notFound(ctx, "Media file missing from storage.");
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

    // BEGIN LLM EDIT: Refuse deletion when stored posts reference the public media URL.
    List<String> referencingPosts = postsRepo.findPostTitlesReferencing(uuid.toString());
    if (!referencingPosts.isEmpty()) {
      ErrorResponses.conflict(ctx, "Media is referenced by post(s): "
          + String.join(", ", referencingPosts) + ".");
      return;
    }
    // END LLM EDIT

    var media = mediaRepo.getImage(uuid);
    if (media.isEmpty()) {
      ErrorResponses.notFound(ctx, "Media not found.");
      return;
    }

    MediaFormat format;
    if (media.get().contentType() == null) {
      format = MediaFormat.JPEG;
    } else {
      var storedFormat = MediaFormat.fromMimeType(media.get().contentType());
      if (storedFormat.isEmpty()) {
        ErrorResponses.serverError(ctx, "Stored media has an unsupported content type.");
        return;
      }
      format = storedFormat.get();
    }

    Path path = Path.of(
        appConfig.getStorageLocation(), "images", uuid + "." + format.fileExtension());
    Path stagedFile = null;
    try {
      if (Files.exists(path)) {
        stagedFile = path.resolveSibling(path.getFileName() + ".deleting-" + UUID.randomUUID());
        moveFile(path, stagedFile);
      }
    } catch (IOException e) {
      ErrorResponses.serverError(ctx, "Failed to stage media file for deletion.");
      return;
    }

    boolean deleted;
    try {
      deleted = mediaRepo.deleteImage(uuid);
    } catch (RuntimeException e) {
      try {
        restoreStagedFile(stagedFile, path);
      } catch (IOException restoreError) {
        e.addSuppressed(restoreError);
        ErrorResponses.serverError(ctx, "Media deletion failed and its file could not be restored.");
        return;
      }
      ErrorResponses.serverError(ctx, "Failed to delete media metadata.");
      return;
    }

    if (!deleted) {
      try {
        restoreStagedFile(stagedFile, path);
      } catch (IOException e) {
        ErrorResponses.serverError(ctx, "Media was not deleted and its file could not be restored.");
        return;
      }
      ErrorResponses.notFound(ctx, "Media not found.");
      return;
    }

    try {
      if (stagedFile != null) {
        Files.delete(stagedFile);
      }
    } catch (IOException e) {
      ErrorResponses.serverError(ctx, "Media metadata was deleted, but its file could not be removed.");
      return;
    }

    ctx.status(204);
  }

  private static void moveFile(Path source, Path target) throws IOException {
    try {
      Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(source, target);
    }
  }

  private static void restoreStagedFile(Path stagedFile, Path originalFile) throws IOException {
    if (stagedFile == null || !Files.exists(stagedFile)) {
      return;
    }
    moveFile(stagedFile, originalFile);
  }
}
