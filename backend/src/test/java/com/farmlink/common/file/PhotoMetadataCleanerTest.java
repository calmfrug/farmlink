package com.farmlink.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.farmlink.support.TestImages;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Random;
import java.util.zip.CRC32;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

class PhotoMetadataCleanerTest {

  private static final String JPEG_TYPE = "image/jpeg";
  private static final String PNG_TYPE = "image/png";
  private static final byte[] PNG_SIGNATURE = {
    (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
  };

  private static final String RESTART_JPEG_BASE64 =
      "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAUDBAQEAwUEBAQFBQUGBwwIBwcHBw8LCwkMEQ8SEhEPERETFhwXExQaFRERGCEYGh0dHx8fExciJCIeJBweHx7/2wBDAQUFBQcGBw4ICA4eFBEUHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh7/wAARCAAgACADASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/90ABAAC/9oADAMBAAIRAxEAPwDyyiiivzo/ss92ooor8+P8iT//0PmGiiiv7LPnT9aaKKK/jQ+iP//Z";

  @Test
  @DisplayName("JPEG에서 GPS EXIF·XMP·IPTC·COM·MPF와 EOI 뒤 둘째 사진을 지우고 화소는 그대로다")
  void jpegDropsMetadataAndKeepsPixels() throws Exception {
    byte[] base = TestImages.jpeg(120, 80);
    ByteArrayOutputStream injected = new ByteArrayOutputStream();
    injected.write(gpsExifSegment("GPS-SECRET-MARKER"));
    injected.write(app1(xmp("XMP-SECRET-MARKER")));
    injected.write(app13("Photoshop 3.0\0IPTC-SECRET-MARKER"));
    injected.write(com("COM-SECRET-MARKER"));
    injected.write(app2("MPF\0MPF-SECRET-MARKER"));
    byte[] withMetadata = insertAfterFirstSegment(base, injected.toByteArray());
    ByteArrayOutputStream withSecondJpeg = new ByteArrayOutputStream();
    withSecondJpeg.write(withMetadata);
    withSecondJpeg.write(
        insertAfterFirstSegment(
            TestImages.jpegWithOrientation(8, 8, 6), app1(gpsExifSegment("SECOND-SECRET-MARKER"))));
    byte[] original = withSecondJpeg.toByteArray();

    byte[] cleaned = PhotoMetadataCleaner.clean(original, JPEG_TYPE);

    for (String marker :
        List.of(
            "GPS-SECRET-MARKER",
            "XMP-SECRET-MARKER",
            "IPTC-SECRET-MARKER",
            "COM-SECRET-MARKER",
            "MPF-SECRET-MARKER",
            "SECOND-SECRET-MARKER")) {
      assertThat(contains(cleaned, marker.getBytes(StandardCharsets.US_ASCII))).isFalse();
    }
    assertThat(contains(cleaned, "Exif".getBytes(StandardCharsets.US_ASCII))).isFalse();
    assertThat(pixels(original)).isEqualTo(pixels(cleaned));
  }

  @Test
  @DisplayName("JFIF APP0, ICC_PROFILE APP2, Adobe APP14는 남는다")
  void jpegKeepsAllowedAppSegments() throws Exception {
    byte[] base = TestImages.jpeg(40, 40);
    ByteArrayOutputStream injected = new ByteArrayOutputStream();
    injected.write(app2("ICC_PROFILE\0ICC-KEEP-MARKER"));
    injected.write(app14("AdobeKEEP-ADOBE"));
    byte[] original = insertAfterFirstSegment(base, injected.toByteArray());

    byte[] cleaned = PhotoMetadataCleaner.clean(original, JPEG_TYPE);

    assertThat(contains(cleaned, "JFIF\0".getBytes(StandardCharsets.US_ASCII))).isTrue();
    assertThat(contains(cleaned, "ICC-KEEP-MARKER".getBytes(StandardCharsets.US_ASCII))).isTrue();
    assertThat(contains(cleaned, "KEEP-ADOBE".getBytes(StandardCharsets.US_ASCII))).isTrue();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("EXIF 방향 6은 little-endian과 big-endian 모두 남고 다른 EXIF 항목은 사라진다")
  void jpegKeepsOrientationSixForBothEndians(boolean littleEndian) {
    byte[] exif = orientationExifSegment(6, littleEndian, "GPS-SECRET-MARKER");
    byte[] original = insertAfterFirstSegment(TestImages.jpeg(64, 48), app1(exif));

    byte[] cleaned = PhotoMetadataCleaner.clean(original, JPEG_TYPE);

    assertThat(contains(cleaned, "GPS-SECRET-MARKER".getBytes(StandardCharsets.US_ASCII)))
        .isFalse();
    assertThat(orientationOf(cleaned)).isEqualTo(6);
  }

  @Test
  @DisplayName("EXIF 방향이 1이면 정리한 JPEG에 EXIF APP1이 없다")
  void jpegDropsExifWhenOrientationIsOne() {
    byte[] exif = orientationExifSegment(1, true, "GPS-SECRET-MARKER");
    byte[] original = insertAfterFirstSegment(TestImages.jpeg(64, 48), app1(exif));

    byte[] cleaned = PhotoMetadataCleaner.clean(original, JPEG_TYPE);

    assertThat(contains(cleaned, "Exif".getBytes(StandardCharsets.US_ASCII))).isFalse();
    assertThat(contains(cleaned, "GPS-SECRET-MARKER".getBytes(StandardCharsets.US_ASCII)))
        .isFalse();
  }

  @Test
  @DisplayName("EXIF 방향이 있으면 JFIF APP0 바로 뒤에 최소 EXIF를 넣는다")
  void jpegInsertsMinimalExifAfterJfif() {
    byte[] original =
        insertAfterFirstSegment(
            TestImages.jpeg(64, 48), app1(orientationExifSegment(6, true, "GPS")));

    byte[] cleaned = PhotoMetadataCleaner.clean(original, JPEG_TYPE);

    int jfifEnd = firstSegmentEnd(cleaned);
    assertThat(jfifEnd).isGreaterThan(2);
    assertThat(cleaned[jfifEnd]).isEqualTo((byte) 0xFF);
    assertThat(cleaned[jfifEnd + 1]).isEqualTo((byte) 0xE1);
    assertThat(cleaned[jfifEnd + 4]).isEqualTo((byte) 'E');
    assertThat(cleaned[jfifEnd + 5]).isEqualTo((byte) 'x');
    assertThat(cleaned[jfifEnd + 6]).isEqualTo((byte) 'i');
    assertThat(cleaned[jfifEnd + 7]).isEqualTo((byte) 'f');
  }

  @Test
  @DisplayName("progressive JPEG와 restart marker가 있는 JPEG의 화소가 같다")
  void progressiveAndRestartJpegsKeepPixels() throws Exception {
    byte[] progressive = TestImages.progressiveJpeg(120, 80);
    byte[] restart = Base64.getDecoder().decode(RESTART_JPEG_BASE64);

    byte[] cleanedProgressive = PhotoMetadataCleaner.clean(progressive, JPEG_TYPE);
    byte[] cleanedRestart = PhotoMetadataCleaner.clean(restart, JPEG_TYPE);

    assertThat(pixels(cleanedProgressive)).isEqualTo(pixels(progressive));
    assertThat(pixels(cleanedRestart)).isEqualTo(pixels(restart));
  }

  @Test
  @DisplayName("마커 앞에 FF 채움 바이트가 있는 JPEG도 정리하면 화소가 그대로다")
  void jpegWithFillBytesKeepsPixels() throws Exception {
    byte[] base = TestImages.jpeg(120, 80);
    int sos = indexOf(base, new byte[] {(byte) 0xFF, (byte) 0xDA});
    byte[] original = insert(base, sos, new byte[] {(byte) 0xFF, (byte) 0xFF});

    byte[] cleaned = PhotoMetadataCleaner.clean(original, JPEG_TYPE);

    assertThat(pixels(cleaned)).isEqualTo(pixels(original));
  }

  @Test
  @DisplayName("progressive JPEG의 스캔 사이에 낀 APP1 조각을 지우고 화소는 그대로다")
  void progressiveJpegDropsMarkerBetweenScans() throws Exception {
    byte[] progressive = TestImages.progressiveJpeg(120, 80);
    int betweenScans = afterFirstScanEnd(progressive);
    byte[] original =
        insert(progressive, betweenScans, app1(gpsExifSegment("BETWEEN-SCAN-MARKER")));

    byte[] cleaned = PhotoMetadataCleaner.clean(original, JPEG_TYPE);

    assertThat(contains(cleaned, "BETWEEN-SCAN-MARKER".getBytes(StandardCharsets.US_ASCII)))
        .isFalse();
    assertThat(pixels(cleaned)).isEqualTo(pixels(original));
  }

  @Test
  @DisplayName("JFIF·ICC·Adobe 없이 EXIF 방향 1만 있는 4:4:4 빨강 계열 JPEG도 정리 전후 화소가 같다")
  void exifOnlyRedJpegKeepsPixels() throws Exception {
    byte[] original =
        insert(
            stripJfif(fullChromaRedJpeg()),
            2,
            app1(orientationExifSegment(1, true, "GPS-SECRET-MARKER")));
    int frame = indexOf(original, new byte[] {(byte) 0xFF, (byte) 0xC0});
    assertThat(new byte[] {original[frame + 11], original[frame + 14], original[frame + 17]})
        .containsOnly(0x11);
    assertThat(contains(original, "JFIF\0".getBytes(StandardCharsets.US_ASCII))).isFalse();
    assertThat(contains(original, "ICC_PROFILE\0".getBytes(StandardCharsets.US_ASCII))).isFalse();
    assertThat(contains(original, "Adobe".getBytes(StandardCharsets.US_ASCII))).isFalse();

    byte[] cleaned = PhotoMetadataCleaner.clean(original, JPEG_TYPE);

    assertThat(contains(cleaned, "Exif".getBytes(StandardCharsets.US_ASCII))).isFalse();
    assertThat(contains(cleaned, "GPS-SECRET-MARKER".getBytes(StandardCharsets.US_ASCII)))
        .isFalse();
    assertThat(pixels(cleaned)).isEqualTo(pixels(original));
  }

  @Test
  @DisplayName("EOI가 없는 잘린 JPEG에서도 EXIF가 사라진다")
  void truncatedJpegWithoutEoiStillDropsExif() {
    byte[] original =
        insertAfterFirstSegment(
            TestImages.jpeg(64, 48), app1(orientationExifSegment(1, true, "GPS-SECRET-MARKER")));
    byte[] truncated = new byte[original.length - 10];
    System.arraycopy(original, 0, truncated, 0, truncated.length);

    byte[] cleaned = PhotoMetadataCleaner.clean(truncated, JPEG_TYPE);

    assertThat(contains(cleaned, "Exif".getBytes(StandardCharsets.US_ASCII))).isFalse();
    assertThat(contains(cleaned, "GPS-SECRET-MARKER".getBytes(StandardCharsets.US_ASCII)))
        .isFalse();
  }

  @Test
  @DisplayName("PNG에서 eXIf·tEXt·iTXt·zTXt·tIME와 IEND 뒤 데이터를 지우고 화소·투명도는 그대로다")
  void pngDropsMetadataAndTrailingData() throws Exception {
    byte[] original = addPngMetadataAndTrailing(TestImages.transparentPng(64, 48));

    byte[] cleaned = PhotoMetadataCleaner.clean(original, PNG_TYPE);

    for (String chunk : List.of("eXIf", "tEXt", "iTXt", "zTXt", "tIME")) {
      assertThat(contains(cleaned, chunk.getBytes(StandardCharsets.US_ASCII))).isFalse();
    }
    assertThat(contains(cleaned, "TRAILING-SECRET".getBytes(StandardCharsets.US_ASCII))).isFalse();
    assertThat(contains(cleaned, "PNG-META-SECRET".getBytes(StandardCharsets.US_ASCII))).isFalse();
    assertThat(pixels(cleaned)).isEqualTo(pixels(original));
  }

  @Test
  @DisplayName("길이가 거짓인 JPEG·PNG에서 예외 없이 끝난다")
  void falseLengthsDoNotThrow() {
    byte[] badJpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0x00, 0x01, 1, 2};
    byte[] badPng =
        new byte[] {
          (byte) 0x89,
          0x50,
          0x4E,
          0x47,
          0x0D,
          0x0A,
          0x1A,
          0x0A,
          (byte) 0xFF,
          (byte) 0xFF,
          (byte) 0xFF,
          (byte) 0xFF,
          'I',
          'D',
          'A',
          'T',
          1,
          2,
          3
        };
    assertThatCode(
            () -> {
              PhotoMetadataCleaner.clean(badJpeg, JPEG_TYPE);
              PhotoMetadataCleaner.clean(badPng, PNG_TYPE);
            })
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("고정 시드로 바이트를 바꾸거나 자른 JPEG·PNG에서도 예외 없이 끝난다")
  void corruptedPhotosDoNotThrow() {
    byte[] jpeg =
        insertAfterFirstSegment(
            TestImages.progressiveJpeg(64, 48), app1(orientationExifSegment(6, true, "GPS")));
    byte[] png = TestImages.transparentPng(64, 48);
    Random random = new Random(99173L);

    assertThatCode(
            () -> {
              for (int i = 0; i < 5_000; i++) {
                PhotoMetadataCleaner.clean(corrupt(jpeg, 3, random), JPEG_TYPE);
                PhotoMetadataCleaner.clean(corrupt(png, 8, random), PNG_TYPE);
              }
            })
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("스캔 밖에 되풀이된 길이 없는 마커와 예약된 마커는 남기지 않는다")
  void strayMarkersAreDropped() {
    ByteArrayOutputStream stray = new ByteArrayOutputStream();
    for (int i = 0; i < 1_000; i++) stray.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xD0});
    stray.writeBytes(segment(0xF0, "RESERVED-SECRET".getBytes(StandardCharsets.US_ASCII)));
    stray.writeBytes(segment(0xC8, "RESERVED-SECRET-C8".getBytes(StandardCharsets.US_ASCII)));
    byte[] base = TestImages.jpeg(64, 48);

    byte[] cleaned =
        PhotoMetadataCleaner.clean(insertAfterFirstSegment(base, stray.toByteArray()), JPEG_TYPE);

    assertThat(cleaned).isEqualTo(base);
  }

  private static byte[] insert(byte[] source, int position, byte[] inserted) {
    byte[] result = new byte[source.length + inserted.length];
    System.arraycopy(source, 0, result, 0, position);
    System.arraycopy(inserted, 0, result, position, inserted.length);
    System.arraycopy(
        source, position, result, position + inserted.length, source.length - position);
    return result;
  }

  private static int afterFirstScanEnd(byte[] jpeg) {
    int position = 2;
    boolean seenScan = false;
    while (position + 3 < jpeg.length) {
      int marker = jpeg[position + 1] & 0xFF;
      if (marker == 0xD9) break;
      if (marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
        position += 2;
        continue;
      }
      int length = ((jpeg[position + 2] & 0xFF) << 8) | (jpeg[position + 3] & 0xFF);
      int end = position + 2 + length;
      if (marker == 0xDA) {
        if (seenScan) break;
        seenScan = true;
        for (int i = end; i + 1 < jpeg.length; i++) {
          if ((jpeg[i] & 0xFF) != 0xFF) continue;
          int next = jpeg[i + 1] & 0xFF;
          if (next != 0x00 && next != 0xFF && (next < 0xD0 || next > 0xD7)) return i;
        }
      }
      position = end;
    }
    throw new AssertionError("첫 스캔 뒤 마커가 없다");
  }

  private static byte[] stripJfif(byte[] jpeg) {
    if ((jpeg[2] & 0xFF) != 0xFF || (jpeg[3] & 0xFF) != 0xE0) return jpeg;
    int length = ((jpeg[4] & 0xFF) << 8) | (jpeg[5] & 0xFF);
    int end = 4 + length;
    byte[] result = new byte[jpeg.length - (end - 2)];
    System.arraycopy(jpeg, 0, result, 0, 2);
    System.arraycopy(jpeg, end, result, 2, jpeg.length - end);
    return result;
  }

  private static byte[] fullChromaRedJpeg() throws IOException {
    BufferedImage image = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
    for (int y = 0; y < image.getHeight(); y++) {
      for (int x = 0; x < image.getWidth(); x++) {
        image.setRGB(x, y, new java.awt.Color(150 + x, 10 + y, 10 + (x + y) / 2).getRGB());
      }
    }
    ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
    try {
      IIOMetadata metadata =
          writer.getDefaultImageMetadata(
              new ImageTypeSpecifier(image), writer.getDefaultWriteParam());
      String format = metadata.getNativeMetadataFormatName();
      IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree(format);
      NodeList components = root.getElementsByTagName("componentSpec");
      for (int i = 0; i < components.getLength(); i++) {
        Element component = (Element) components.item(i);
        component.setAttribute("HsamplingFactor", "1");
        component.setAttribute("VsamplingFactor", "1");
      }
      metadata.setFromTree(format, root);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (ImageOutputStream output = new MemoryCacheImageOutputStream(out)) {
        writer.setOutput(output);
        writer.write(null, new IIOImage(image, null, metadata), null);
      }
      return out.toByteArray();
    } finally {
      writer.dispose();
    }
  }

  private static byte[] corrupt(byte[] photo, int signatureLength, Random random) {
    int length = signatureLength + random.nextInt(photo.length - signatureLength + 1);
    byte[] corrupted = Arrays.copyOf(photo, length);
    for (int i = 0; i < 5 && length > signatureLength; i++) {
      corrupted[signatureLength + random.nextInt(length - signatureLength)] =
          (byte) random.nextInt(256);
    }
    return corrupted;
  }

  private static byte[] addPngMetadataAndTrailing(byte[] png) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(png, 0, 8);
    int ihdrEnd = 8 + 12 + 13;
    out.write(png, 8, ihdrEnd - 8);
    out.write(pngChunk("eXIf", "PNG-META-SECRET".getBytes(StandardCharsets.US_ASCII)));
    out.write(pngChunk("tEXt", "PNG-META-SECRET\0text".getBytes(StandardCharsets.US_ASCII)));
    out.write(pngChunk("iTXt", "PNG-META-SECRET\0itxt".getBytes(StandardCharsets.US_ASCII)));
    out.write(pngChunk("zTXt", "PNG-META-SECRET\0ztxt".getBytes(StandardCharsets.US_ASCII)));
    out.write(pngChunk("tIME", new byte[] {7, (byte) 228, 12, 19, 0, 0, 0}));
    out.write(png, ihdrEnd, png.length - ihdrEnd);
    out.write("TRAILING-SECRET".getBytes(StandardCharsets.US_ASCII));
    return out.toByteArray();
  }

  private static byte[] pngChunk(String type, byte[] data) throws IOException {
    ByteArrayOutputStream chunk = new ByteArrayOutputStream();
    chunk.write((data.length >>> 24) & 0xFF);
    chunk.write((data.length >>> 16) & 0xFF);
    chunk.write((data.length >>> 8) & 0xFF);
    chunk.write(data.length & 0xFF);
    byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
    byte[] typeAndData = new byte[4 + data.length];
    System.arraycopy(typeBytes, 0, typeAndData, 0, 4);
    System.arraycopy(data, 0, typeAndData, 4, data.length);
    chunk.write(typeAndData);
    CRC32 crc = new CRC32();
    crc.update(typeAndData);
    long value = crc.getValue();
    chunk.write((int) ((value >>> 24) & 0xFF));
    chunk.write((int) ((value >>> 16) & 0xFF));
    chunk.write((int) ((value >>> 8) & 0xFF));
    chunk.write((int) (value & 0xFF));
    return chunk.toByteArray();
  }

  private static byte[] orientationExifSegment(
      int orientation, boolean littleEndian, String gpsMarker) {
    ByteArrayOutputStream tiff = new ByteArrayOutputStream();
    if (littleEndian) {
      tiff.writeBytes(new byte[] {'I', 'I', 42, 0});
      tiff.writeBytes(new byte[] {8, 0, 0, 0});
      tiff.writeBytes(new byte[] {2, 0});
      tiff.writeBytes(new byte[] {0x12, 0x01, 3, 0, 1, 0, 0, 0, (byte) orientation, 0, 0, 0});
      tiff.writeBytes(new byte[] {0x25, (byte) 0x88, 4, 0, 1, 0, 0, 0});
      int gpsOffset = 8 + 2 + 24 + 4;
      tiff.writeBytes(
          new byte[] {
            (byte) (gpsOffset & 0xFF),
            (byte) ((gpsOffset >>> 8) & 0xFF),
            (byte) ((gpsOffset >>> 16) & 0xFF),
            (byte) ((gpsOffset >>> 24) & 0xFF)
          });
      tiff.writeBytes(new byte[] {0, 0, 0, 0});
      byte[] marker = gpsMarker.getBytes(StandardCharsets.US_ASCII);
      tiff.writeBytes(new byte[] {1, 0});
      tiff.writeBytes(
          new byte[] {0x01, 0x00, 2, 0, (byte) marker.length, 0, 0, 0, (byte) (gpsOffset + 18)});
      tiff.writeBytes(marker);
      tiff.writeBytes(new byte[] {0, 0, 0, 0});
    } else {
      tiff.writeBytes(new byte[] {'M', 'M', 0, 42});
      tiff.writeBytes(new byte[] {0, 0, 0, 8});
      tiff.writeBytes(new byte[] {0, 2});
      tiff.writeBytes(new byte[] {0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0});
      tiff.writeBytes(new byte[] {(byte) 0x88, 0x25, 0, 4, 0, 0, 0, 1});
      int gpsOffset = 8 + 2 + 24 + 4;
      tiff.writeBytes(new byte[] {0, 0, 0, (byte) gpsOffset});
      tiff.writeBytes(new byte[] {0, 0, 0, 0});
      byte[] marker = gpsMarker.getBytes(StandardCharsets.US_ASCII);
      tiff.writeBytes(new byte[] {0, 1});
      tiff.writeBytes(
          new byte[] {0, 1, 0, 2, 0, 0, 0, (byte) marker.length, 0, 0, 0, (byte) (gpsOffset + 18)});
      tiff.writeBytes(marker);
      tiff.writeBytes(new byte[] {0, 0, 0, 0});
    }
    ByteArrayOutputStream exif = new ByteArrayOutputStream();
    exif.writeBytes("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
    exif.writeBytes(tiff.toByteArray());
    return exif.toByteArray();
  }

  private static byte[] gpsExifSegment(String marker) {
    return orientationExifSegment(1, true, marker);
  }

  private static byte[] app1(byte[] exifPayload) {
    return segment(0xE1, exifPayload);
  }

  private static byte[] app2(String payload) {
    return segment(0xE2, payload.getBytes(StandardCharsets.US_ASCII));
  }

  private static byte[] app13(String payload) {
    return segment(0xED, payload.getBytes(StandardCharsets.US_ASCII));
  }

  private static byte[] app14(String payload) {
    return segment(0xEE, payload.getBytes(StandardCharsets.US_ASCII));
  }

  private static byte[] com(String payload) {
    return segment(0xFE, payload.getBytes(StandardCharsets.US_ASCII));
  }

  private static byte[] xmp(String marker) {
    return ("http://ns.adobe.com/xap/1.0/\0<x:xmpmeta>" + marker + "</x:xmpmeta>")
        .getBytes(StandardCharsets.US_ASCII);
  }

  private static byte[] segment(int code, byte[] payload) {
    byte[] result = new byte[4 + payload.length];
    result[0] = (byte) 0xFF;
    result[1] = (byte) code;
    int length = payload.length + 2;
    result[2] = (byte) (length >>> 8);
    result[3] = (byte) length;
    System.arraycopy(payload, 0, result, 4, payload.length);
    return result;
  }

  private static byte[] insertAfterFirstSegment(byte[] jpeg, byte[] inserted) {
    int insertAt = firstSegmentEnd(jpeg);
    byte[] result = new byte[jpeg.length + inserted.length];
    System.arraycopy(jpeg, 0, result, 0, insertAt);
    System.arraycopy(inserted, 0, result, insertAt, inserted.length);
    System.arraycopy(jpeg, insertAt, result, insertAt + inserted.length, jpeg.length - insertAt);
    return result;
  }

  private static int firstSegmentEnd(byte[] jpeg) {
    int i = 2;
    if (jpeg.length > i + 1 && (jpeg[i] & 0xFF) == 0xFF && (jpeg[i + 1] & 0xFF) != 0xD9) {
      int length = ((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF);
      return i + 2 + length;
    }
    return 2;
  }

  private static int orientationOf(byte[] jpeg) {
    int i = 2;
    while (i + 3 < jpeg.length) {
      if ((jpeg[i] & 0xFF) != 0xFF) {
        i++;
        continue;
      }
      int code = jpeg[i + 1] & 0xFF;
      if (code == 0xD9 || code == 0xDA) break;
      if (code >= 0xD0 && code <= 0xD7) {
        i += 2;
        continue;
      }
      int length = ((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF);
      if (code == 0xE1 && startsWith(jpeg, i + 4, "Exif\0\0".getBytes(StandardCharsets.US_ASCII))) {
        return tiffOrientation(jpeg, i + 10);
      }
      i += 2 + length;
    }
    throw new AssertionError("EXIF APP1이 없다");
  }

  private static int tiffOrientation(byte[] jpeg, int tiff) {
    boolean little = jpeg[tiff] == 'I';
    int ifd = tiff + (little ? le32(jpeg, tiff + 4) : be32(jpeg, tiff + 4));
    int count = little ? u16le(jpeg, ifd) : u16be(jpeg, ifd);
    int entry = ifd + 2;
    for (int i = 0; i < count; i++, entry += 12) {
      int tag = little ? u16le(jpeg, entry) : u16be(jpeg, entry);
      if (tag == 0x0112) {
        return little ? u16le(jpeg, entry + 8) : u16be(jpeg, entry + 8);
      }
    }
    return 1;
  }

  private static int u16le(byte[] b, int o) {
    return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
  }

  private static int u16be(byte[] b, int o) {
    return ((b[o] & 0xFF) << 8) | (b[o + 1] & 0xFF);
  }

  private static int le32(byte[] b, int o) {
    return (b[o] & 0xFF)
        | ((b[o + 1] & 0xFF) << 8)
        | ((b[o + 2] & 0xFF) << 16)
        | ((b[o + 3] & 0xFF) << 24);
  }

  private static int be32(byte[] b, int o) {
    return ((b[o] & 0xFF) << 24)
        | ((b[o + 1] & 0xFF) << 16)
        | ((b[o + 2] & 0xFF) << 8)
        | (b[o + 3] & 0xFF);
  }

  private static boolean contains(byte[] haystack, byte[] needle) {
    return indexOf(haystack, needle) >= 0;
  }

  private static boolean startsWith(byte[] bytes, int offset, byte[] prefix) {
    if (offset < 0 || offset + prefix.length > bytes.length) return false;
    for (int i = 0; i < prefix.length; i++) {
      if (bytes[offset + i] != prefix[i]) return false;
    }
    return true;
  }

  private static int indexOf(byte[] haystack, byte[] needle) {
    outer:
    for (int i = 0; i + needle.length <= haystack.length; i++) {
      for (int j = 0; j < needle.length; j++) {
        if (haystack[i + j] != needle[j]) continue outer;
      }
      return i;
    }
    return -1;
  }

  private static BufferedImage image(byte[] content) throws IOException {
    return ImageIO.read(new ByteArrayInputStream(content));
  }

  private static int[] pixels(byte[] content) throws IOException {
    BufferedImage image = image(content);
    assertThat(image).isNotNull();
    return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
  }
}
