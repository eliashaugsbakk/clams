package no.eliashaugsbakk.clams.server.model;

import java.util.Arrays;
import java.util.Optional;
import org.apache.commons.imaging.ImageFormat;
import org.apache.commons.imaging.ImageFormats;

public enum MediaFormat {
  JPEG("jpeg", "image/jpeg", ImageFormats.JPEG);

  private final String fileExtension;
  private final String mimeType;
  private final ImageFormat imageFormat;

  MediaFormat(String fileExtension, String mimeType, ImageFormat imageFormat) {
    this.fileExtension = fileExtension;
    this.mimeType = mimeType;
    this.imageFormat = imageFormat;
  }

  public String fileExtension() {
    return fileExtension;
  }

  public String mimeType() {
    return mimeType;
  }

  public static Optional<MediaFormat> fromImageFormat(ImageFormat imageFormat) {
    return Arrays.stream(values())
        .filter(format -> format.imageFormat == imageFormat)
        .findFirst();
  }
}
