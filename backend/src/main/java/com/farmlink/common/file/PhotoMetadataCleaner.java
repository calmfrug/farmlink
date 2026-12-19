package com.farmlink.common.file;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Set;

final class PhotoMetadataCleaner {

  private static final int SOI = 0xD8;
  private static final int EOI = 0xD9;
  private static final int SOS = 0xDA;
  private static final int APP0 = 0xE0;
  private static final int APP1 = 0xE1;
  private static final int APP2 = 0xE2;
  private static final int APP14 = 0xEE;
  private static final int JPG = 0xC8;
  private static final byte[] JFIF = ascii("JFIF\0");
  private static final byte[] EXIF = ascii("Exif\0\0");
  private static final byte[] ICC_PROFILE = ascii("ICC_PROFILE\0");
  private static final byte[] ADOBE = ascii("Adobe");
  private static final int ORIENTATION_TAG = 0x0112;
  private static final int SHORT_TYPE = 3;

  private static final int PNG_SIGNATURE_LENGTH = 8;
  private static final int PNG_CHUNK_OVERHEAD = 12;
  private static final Set<String> PNG_KEPT_CHUNKS =
      Set.of(
          "IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA", "cHRM", "sRGB", "iCCP", "cICP", "sBIT",
          "bKGD", "pHYs");

  private PhotoMetadataCleaner() {}

  static byte[] clean(byte[] content, String contentType) {
    return "image/jpeg".equals(contentType) ? cleanJpeg(content) : cleanPng(content);
  }

  private static byte[] cleanJpeg(byte[] content) {
    ByteArrayOutputStream out = new ByteArrayOutputStream(content.length);
    writeMarker(out, SOI);
    int exifPosition = out.size();
    int orientation = 0;
    int position = 2;
    while ((position = nextMarker(content, position)) < content.length) {
      int marker = unsigned(content[position + 1]);
      if (marker == EOI) {
        writeMarker(out, EOI);
        break;
      }
      if (hasNoLength(marker)) {
        position += 2;
        continue;
      }
      int payload = Math.min(position + 4, content.length);
      int end = segmentEnd(content, position);
      if (marker == APP1 && orientation == 0 && startsWith(content, payload, end, EXIF)) {
        orientation = readOrientation(content, payload + EXIF.length, end);
      }
      if (isKept(marker, content, payload, end)) {
        boolean first = out.size() == 2;
        out.write(content, position, end - position);
        if (first && marker == APP0) exifPosition = out.size();
      }
      position = end;
      if (marker == SOS) {
        position = scanEnd(content, end);
        out.write(content, end, position - end);
      }
    }
    byte[] cleaned = out.toByteArray();
    return orientation > 1 ? insert(cleaned, exifPosition, orientationExif(orientation)) : cleaned;
  }

  private static int nextMarker(byte[] content, int from) {
    for (int i = from; i + 1 < content.length; i++) {
      if (unsigned(content[i]) == 0xFF && unsigned(content[i + 1]) != 0xFF) return i;
    }
    return content.length;
  }

  private static int scanEnd(byte[] content, int from) {
    for (int i = from; i + 1 < content.length; i++) {
      if (unsigned(content[i]) != 0xFF) continue;
      int next = unsigned(content[i + 1]);
      if (next != 0x00 && next != 0xFF && !isRestart(next)) return i;
    }
    return content.length;
  }

  private static int segmentEnd(byte[] content, int position) {
    if (position + 4 > content.length) return content.length;
    int length = unsigned(content[position + 2]) << 8 | unsigned(content[position + 3]);
    return Math.min(content.length, position + 2 + Math.max(2, length));
  }

  private static boolean hasNoLength(int marker) {
    return marker <= 0x01 || marker == SOI || isRestart(marker);
  }

  private static boolean isRestart(int marker) {
    return marker >= 0xD0 && marker <= 0xD7;
  }

  private static boolean isKept(int marker, byte[] content, int payload, int end) {
    return switch (marker) {
      case APP0 -> end - payload < JFIF.length || startsWith(content, payload, end, JFIF);
      case APP2 -> startsWith(content, payload, end, ICC_PROFILE);
      case APP14 -> startsWith(content, payload, end, ADOBE);
      case JPG -> false;
      default -> marker >= 0xC0 && marker <= 0xDF;
    };
  }

  private static int readOrientation(byte[] content, int start, int end) {
    ByteBuffer tiff = ByteBuffer.wrap(content, start, end - start).slice();
    if (tiff.limit() < 8) return 1;
    if (tiff.get(0) == 'I') tiff.order(ByteOrder.LITTLE_ENDIAN);
    int directory = tiff.getInt(4);
    if (directory < 8 || directory > tiff.limit() - 2) return 1;
    int count = Short.toUnsignedInt(tiff.getShort(directory));
    int entry = directory + 2;
    for (int i = 0; i < count && entry <= tiff.limit() - 12; i++, entry += 12) {
      if (tiff.getShort(entry) == ORIENTATION_TAG) {
        int value = tiff.getShort(entry + 8);
        return tiff.getShort(entry + 2) == SHORT_TYPE && value >= 1 && value <= 8 ? value : 1;
      }
    }
    return 1;
  }

  private static byte[] orientationExif(int orientation) {
    return ByteBuffer.allocate(36)
        .putShort((short) (0xFF00 | APP1))
        .putShort((short) 34)
        .put(EXIF)
        .put(ascii("MM"))
        .putShort((short) 42)
        .putInt(8)
        .putShort((short) 1)
        .putShort((short) ORIENTATION_TAG)
        .putShort((short) SHORT_TYPE)
        .putInt(1)
        .putShort((short) orientation)
        .array();
  }

  private static byte[] cleanPng(byte[] content) {
    ByteArrayOutputStream out = new ByteArrayOutputStream(content.length);
    out.write(content, 0, PNG_SIGNATURE_LENGTH);
    int position = PNG_SIGNATURE_LENGTH;
    while (position + 8 <= content.length) {
      long length = Integer.toUnsignedLong(ByteBuffer.wrap(content).getInt(position));
      String type = new String(content, position + 4, 4, StandardCharsets.US_ASCII);
      int end = (int) Math.min(content.length, position + PNG_CHUNK_OVERHEAD + length);
      if (PNG_KEPT_CHUNKS.contains(type)) out.write(content, position, end - position);
      if ("IEND".equals(type)) return out.toByteArray();
      position = end;
    }
    out.write(content, position, content.length - position);
    return out.toByteArray();
  }

  private static byte[] insert(byte[] content, int position, byte[] inserted) {
    return ByteBuffer.allocate(content.length + inserted.length)
        .put(content, 0, position)
        .put(inserted)
        .put(content, position, content.length - position)
        .array();
  }

  private static void writeMarker(ByteArrayOutputStream out, int marker) {
    out.write(0xFF);
    out.write(marker);
  }

  private static boolean startsWith(byte[] content, int start, int end, byte[] prefix) {
    if (end - start < prefix.length) return false;
    for (int i = 0; i < prefix.length; i++) {
      if (content[start + i] != prefix[i]) return false;
    }
    return true;
  }

  private static int unsigned(byte value) {
    return Byte.toUnsignedInt(value);
  }

  private static byte[] ascii(String value) {
    return value.getBytes(StandardCharsets.US_ASCII);
  }
}
