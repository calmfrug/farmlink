package com.farmlink.common.file;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Optional;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import net.coobird.thumbnailator.Thumbnails;
import net.coobird.thumbnailator.util.exif.ExifFilterUtils;
import net.coobird.thumbnailator.util.exif.ExifUtils;
import net.coobird.thumbnailator.util.exif.Orientation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class ThumbnailMaker {

  private static final Logger log = LoggerFactory.getLogger(ThumbnailMaker.class);
  private static final long MAX_PIXELS = 50_000_000L;
  private static final int MAX_SIDE = 256;
  private static final int MIN_DECODED_LONG_SIDE = MAX_SIDE * 2;
  private static final String JPEG_TYPE = "image/jpeg";
  private static final String PNG_TYPE = "image/png";

  Optional<byte[]> make(byte[] content, String contentType) {
    try (ImageInputStream input =
        new MemoryCacheImageInputStream(new ByteArrayInputStream(content))) {
      Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
      if (!readers.hasNext()) return Optional.empty();
      ImageReader reader = readers.next();
      try {
        reader.setInput(input, true, true);
        int width = reader.getWidth(0);
        int height = reader.getHeight(0);
        if (exceedsPixelLimit(width, height)) return Optional.empty();
        Orientation orientation = orientationOf(reader, contentType);
        BufferedImage source = decode(reader, width, height);
        BufferedImage oriented = ExifFilterUtils.getFilterForOrientation(orientation).apply(source);
        return Optional.of(scale(oriented, contentType));
      } catch (IOException | RuntimeException e) {
        log.info("썸네일을 만들지 못했습니다. {}", e.getClass().getSimpleName());
        return Optional.empty();
      } finally {
        reader.dispose();
      }
    } catch (IOException | RuntimeException e) {
      log.info("썸네일을 만들지 못했습니다. {}", e.getClass().getSimpleName());
      return Optional.empty();
    }
  }

  static boolean exceedsPixelLimit(int width, int height) {
    return (long) width * height > MAX_PIXELS;
  }

  private static Orientation orientationOf(ImageReader reader, String contentType)
      throws IOException {
    if (!JPEG_TYPE.equals(contentType)) return Orientation.TOP_LEFT;
    Orientation orientation = ExifUtils.getExifOrientation(reader, 0);
    return orientation == null ? Orientation.TOP_LEFT : orientation;
  }

  private static BufferedImage decode(ImageReader reader, int width, int height)
      throws IOException {
    var param = reader.getDefaultReadParam();
    int subsampling = Math.max(1, Math.max(width, height) / MIN_DECODED_LONG_SIDE);
    if (subsampling > 1) {
      param.setSourceSubsampling(subsampling, subsampling, 0, 0);
    }
    return reader.read(0, param);
  }

  private static byte[] scale(BufferedImage source, String contentType) throws IOException {
    int boxWidth = Math.min(MAX_SIDE, source.getWidth());
    int boxHeight = Math.min(MAX_SIDE, source.getHeight());
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    Thumbnails.of(source)
        .size(boxWidth, boxHeight)
        .keepAspectRatio(true)
        .outputFormat(PNG_TYPE.equals(contentType) ? "png" : "jpg")
        .toOutputStream(out);
    return out.toByteArray();
  }
}
