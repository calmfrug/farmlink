package com.farmlink.common.file;

import java.util.Optional;

public final class ValidatedFile {

  private final String originalName;
  private final String contentType;
  private final byte[] content;
  private final byte[] thumbnail;

  ValidatedFile(String originalName, String contentType, byte[] content, byte[] thumbnail) {
    this.originalName = originalName;
    this.contentType = contentType;
    this.content = content;
    this.thumbnail = thumbnail;
  }

  public String originalName() {
    return originalName;
  }

  public String contentType() {
    return contentType;
  }

  public long sizeBytes() {
    return content.length;
  }

  public boolean hasThumbnail() {
    return thumbnail != null;
  }

  byte[] content() {
    return content;
  }

  Optional<byte[]> thumbnail() {
    return Optional.ofNullable(thumbnail);
  }
}
