package no.eliashaugsbakk.clams.server.model;

import java.util.Arrays;
import java.util.Optional;
import org.apache.commons.imaging.ImageFormat;
import org.apache.commons.imaging.ImageFormats;

public enum MediaFormat {
  JPEG("jpeg", "image/jpeg", 20L * 1024 * 1024, ImageFormats.JPEG, false),
  MP4("mp4", "video/mp4", 250L * 1024 * 1024, null, true);

  public static final int MAX_JPEG_DIMENSION_PIXELS = 3840;

  private final String fileExtension;
  private final String mimeType;
  private final long maxFileSizeBytes;
  private final ImageFormat imageFormat;
  private final boolean supportsByteRanges;

  MediaFormat(
      String fileExtension,
      String mimeType,
      long maxFileSizeBytes,
      ImageFormat imageFormat,
      boolean supportsByteRanges) {
    this.fileExtension = fileExtension;
    this.mimeType = mimeType;
    this.maxFileSizeBytes = maxFileSizeBytes;
    this.imageFormat = imageFormat;
    this.supportsByteRanges = supportsByteRanges;
  }

  public static Optional<MediaFormat> fromFilename(String filename) {
    if (filename == null) {
      return Optional.empty();
    }
    int extensionSeparator = filename.lastIndexOf('.');
    if (extensionSeparator < 0) {
      return Optional.empty();
    }
    return fromExtension(filename.substring(extensionSeparator + 1));
  }

  public static Optional<MediaFormat> fromExtension(String extension) {
    return Arrays.stream(values())
        .filter(format -> format.fileExtension.equalsIgnoreCase(extension))
        .findFirst();
  }

  public static Optional<MediaFormat> fromMimeType(String mimeType) {
    if (mimeType == null) {
      return Optional.empty();
    }
    return Arrays.stream(values())
        .filter(format -> format.mimeType.equalsIgnoreCase(mimeType))
        .findFirst();
  }

  public String fileExtension() {
    return fileExtension;
  }

  public String mimeType() {
    return mimeType;
  }

  public long maxFileSizeBytes() {
    return maxFileSizeBytes;
  }

  public boolean supportsByteRanges() {
    return supportsByteRanges;
  }

  public static Optional<MediaFormat> fromImageFormat(ImageFormat imageFormat) {
    return Arrays.stream(values())
        .filter(format -> format.imageFormat != null && format.imageFormat == imageFormat)
        .findFirst();
  }
}
