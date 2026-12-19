package com.farmlink.support;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

public final class TestImages {

  private TestImages() {}

  public static byte[] jpeg(int width, int height) {
    return encode(quadrants(width, height, BufferedImage.TYPE_INT_RGB), "jpg");
  }

  public static byte[] png(int width, int height) {
    return encode(quadrants(width, height, BufferedImage.TYPE_INT_RGB), "png");
  }

  public static byte[] transparentPng(int width, int height) {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = image.createGraphics();
    g.setColor(new Color(255, 0, 0, 255));
    g.fillRect(width / 2, 0, width - width / 2, height);
    g.dispose();
    return encode(image, "png");
  }

  public static byte[] jpegWithOrientation(int width, int height, int orientation) {
    return insertExifOrientation(jpeg(width, height), orientation);
  }

  public static byte[] progressiveJpeg(int width, int height) {
    BufferedImage image = quadrants(width, height, BufferedImage.TYPE_INT_RGB);
    ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
    try {
      ImageWriteParam param = writer.getDefaultWriteParam();
      param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (ImageOutputStream ios = new MemoryCacheImageOutputStream(out)) {
        writer.setOutput(ios);
        writer.write(null, new IIOImage(image, null, null), param);
      }
      return out.toByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } finally {
      writer.dispose();
    }
  }

  public static byte[] encode(BufferedImage image, String format) {
    try {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      if (!ImageIO.write(image, format, out)) {
        throw new IllegalStateException("no ImageIO writer for " + format);
      }
      return out.toByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static BufferedImage quadrants(int width, int height, int type) {
    BufferedImage image = new BufferedImage(width, height, type);
    int halfWidth = width / 2;
    int halfHeight = height / 2;
    Graphics2D g = image.createGraphics();
    g.setColor(Color.RED);
    g.fillRect(0, 0, halfWidth, halfHeight);
    g.setColor(Color.GREEN);
    g.fillRect(halfWidth, 0, width - halfWidth, halfHeight);
    g.setColor(Color.BLUE);
    g.fillRect(0, halfHeight, halfWidth, height - halfHeight);
    g.setColor(Color.WHITE);
    g.fillRect(halfWidth, halfHeight, width - halfWidth, height - halfHeight);
    g.dispose();
    return image;
  }

  private static byte[] insertExifOrientation(byte[] jpeg, int orientation) {
    byte[] tiff = {
      'I',
      'I',
      42,
      0,
      8,
      0,
      0,
      0,
      1,
      0,
      0x12,
      0x01,
      3,
      0,
      1,
      0,
      0,
      0,
      (byte) orientation,
      0,
      0,
      0,
      0,
      0,
      0,
      0
    };
    byte[] payload = new byte[6 + tiff.length];
    payload[0] = 'E';
    payload[1] = 'x';
    payload[2] = 'i';
    payload[3] = 'f';
    System.arraycopy(tiff, 0, payload, 6, tiff.length);
    byte[] app1 = new byte[4 + payload.length];
    app1[0] = (byte) 0xFF;
    app1[1] = (byte) 0xE1;
    int length = payload.length + 2;
    app1[2] = (byte) (length >>> 8);
    app1[3] = (byte) length;
    System.arraycopy(payload, 0, app1, 4, payload.length);
    int insertAt = 2;
    if (jpeg.length > 5 && (jpeg[2] & 0xFF) == 0xFF && (jpeg[3] & 0xFF) == 0xE0) {
      int app0Length = ((jpeg[4] & 0xFF) << 8) | (jpeg[5] & 0xFF);
      insertAt = 4 + app0Length;
    }
    byte[] result = new byte[jpeg.length + app1.length];
    System.arraycopy(jpeg, 0, result, 0, insertAt);
    System.arraycopy(app1, 0, result, insertAt, app1.length);
    System.arraycopy(jpeg, insertAt, result, insertAt + app1.length, jpeg.length - insertAt);
    return result;
  }
}
