package com.farmlink.common.file;

/** 형식 검사를 통과한 파일. FileStorage#validate가 만들고 FileStorage#store만 받는다. */
public final class ValidatedFile {

  private final String originalName;
  private final String contentType;
  private final byte[] content;

  ValidatedFile(String originalName, String contentType, byte[] content) {
    this.originalName = originalName;
    this.contentType = contentType;
    this.content = content;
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

  byte[] content() {
    return content;
  }
}
