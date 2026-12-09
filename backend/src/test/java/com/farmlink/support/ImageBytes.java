package com.farmlink.support;

import java.nio.charset.StandardCharsets;

public final class ImageBytes {

  public static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};
  public static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3};
  public static final byte[] GIF = "GIF89a....".getBytes(StandardCharsets.US_ASCII);
  public static final byte[] WEBP = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII);
  public static final byte[] TEXT = "not an image".getBytes(StandardCharsets.UTF_8);

  private ImageBytes() {}
}
