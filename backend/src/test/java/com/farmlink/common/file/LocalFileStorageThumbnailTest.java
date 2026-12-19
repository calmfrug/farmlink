package com.farmlink.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.support.ImageBytes;
import com.farmlink.support.TestImages;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

class LocalFileStorageThumbnailTest {

  @TempDir Path dir;
  LocalFileStorage storage;

  @BeforeEach
  void setUp() {
    storage = new LocalFileStorage(dir.toString());
  }

  private static MockMultipartFile file(String name, byte[] content) {
    return new MockMultipartFile("file", name, "application/octet-stream", content);
  }

  private long fileCount() throws IOException {
    try (Stream<Path> s = Files.list(dir)) {
      return s.count();
    }
  }

  private static BufferedImage read(Path path) throws IOException {
    return ImageIO.read(path.toFile());
  }

  private static void assertColor(BufferedImage image, int x, int y, Color expected) {
    int rgb = image.getRGB(x, y);
    int r = (rgb >> 16) & 0xFF;
    int g = (rgb >> 8) & 0xFF;
    int b = rgb & 0xFF;
    if (expected == Color.RED) {
      assertThat(r).isGreaterThan(180);
      assertThat(g).isLessThan(80);
      assertThat(b).isLessThan(80);
    } else if (expected == Color.GREEN) {
      assertThat(r).isLessThan(80);
      assertThat(g).isGreaterThan(180);
      assertThat(b).isLessThan(80);
    } else if (expected == Color.BLUE) {
      assertThat(r).isLessThan(80);
      assertThat(g).isLessThan(80);
      assertThat(b).isGreaterThan(180);
    } else {
      assertThat(r).isGreaterThan(200);
      assertThat(g).isGreaterThan(200);
      assertThat(b).isGreaterThan(200);
    }
  }

  @Test
  @DisplayName("1200x800 JPEG를 저장하면 원본은 그대로이고 썸네일은 긴 변 256px의 JPEG다")
  void jpegThumbnail() throws Exception {
    byte[] original = TestImages.jpeg(1200, 800);

    StoredFile stored = storage.save(file("a.jpg", original));

    assertThat(Files.readAllBytes(dir.resolve(stored.storedName()))).isEqualTo(original);
    Path thumb = dir.resolve(stored.storedName() + "-thumb");
    assertThat(Files.exists(thumb)).isTrue();
    byte[] thumbBytes = Files.readAllBytes(thumb);
    assertThat(thumbBytes[0]).isEqualTo((byte) 0xFF);
    assertThat(thumbBytes[1]).isEqualTo((byte) 0xD8);
    BufferedImage image = read(thumb);
    assertThat(image.getWidth()).isEqualTo(256);
    assertThat(image.getHeight()).isBetween(170, 171);
  }

  @Test
  @DisplayName("PNG 썸네일은 PNG이고 투명한 픽셀이 투명하게 남는다")
  void pngThumbnailKeepsTransparency() throws Exception {
    byte[] original = TestImages.transparentPng(1024, 512);

    StoredFile stored = storage.save(file("a.png", original));

    Path thumb = dir.resolve(stored.storedName() + "-thumb");
    byte[] thumbBytes = Files.readAllBytes(thumb);
    assertThat(thumbBytes[0]).isEqualTo((byte) 0x89);
    assertThat(thumbBytes[1]).isEqualTo((byte) 0x50);
    BufferedImage image = read(thumb);
    assertThat(image.getWidth()).isEqualTo(256);
    assertThat(image.getHeight()).isEqualTo(128);
    assertThat(image.getRGB(32, 64) >>> 24).isZero();
    assertThat(image.getRGB(224, 64) >>> 24).isEqualTo(255);
  }

  @Test
  @DisplayName("긴 변이 256px 이하인 사진은 썸네일이 원본보다 커지지 않는다")
  void smallImageIsNotEnlarged() throws Exception {
    StoredFile stored = storage.save(file("a.png", TestImages.png(200, 120)));

    BufferedImage image = read(dir.resolve(stored.storedName() + "-thumb"));

    assertThat(image.getWidth()).isEqualTo(200);
    assertThat(image.getHeight()).isEqualTo(120);
  }

  @Test
  @DisplayName("EXIF 방향 6인 가로 JPEG의 썸네일은 세로이고 회전한 색 위치가 맞다")
  void exifOrientationIsApplied() throws Exception {
    byte[] original = TestImages.jpegWithOrientation(1200, 800, 6);

    StoredFile stored = storage.save(file("a.jpg", original));

    BufferedImage image = read(dir.resolve(stored.storedName() + "-thumb"));
    assertThat(image.getWidth()).isBetween(170, 171);
    assertThat(image.getHeight()).isEqualTo(256);
    int w = image.getWidth();
    int h = image.getHeight();
    assertColor(image, w / 4, h / 4, Color.BLUE);
    assertColor(image, 3 * w / 4, h / 4, Color.RED);
    assertColor(image, w / 4, 3 * h / 4, Color.WHITE);
    assertColor(image, 3 * w / 4, 3 * h / 4, Color.GREEN);
  }

  @Test
  @DisplayName("EXIF 방향 6이 big-endian TIFF인 JPEG도 세로 썸네일로 회전한다")
  void bigEndianExifOrientationIsApplied() throws Exception {
    byte[] original = insertAfterFirstSegment(TestImages.jpeg(1200, 800), bigEndianExif(6));

    StoredFile stored = storage.save(file("a.jpg", original));

    BufferedImage image = read(dir.resolve(stored.storedName() + "-thumb"));
    assertThat(image.getWidth()).isBetween(170, 171);
    assertThat(image.getHeight()).isEqualTo(256);
    int w = image.getWidth();
    int h = image.getHeight();
    assertColor(image, w / 4, h / 4, Color.BLUE);
    assertColor(image, 3 * w / 4, h / 4, Color.RED);
    assertColor(image, w / 4, 3 * h / 4, Color.WHITE);
    assertColor(image, 3 * w / 4, 3 * h / 4, Color.GREEN);
  }

  private static byte[] bigEndianExif(int orientation) {
    byte[] exif = {
      'E',
      'x',
      'i',
      'f',
      0,
      0,
      'M',
      'M',
      0,
      42,
      0,
      0,
      0,
      8,
      0,
      1,
      0x01,
      0x12,
      0,
      3,
      0,
      0,
      0,
      1,
      0,
      (byte) orientation,
      0,
      0,
      0,
      0,
      0,
      0
    };
    byte[] segment = new byte[4 + exif.length];
    segment[0] = (byte) 0xFF;
    segment[1] = (byte) 0xE1;
    int length = exif.length + 2;
    segment[2] = (byte) (length >>> 8);
    segment[3] = (byte) length;
    System.arraycopy(exif, 0, segment, 4, exif.length);
    return segment;
  }

  private static byte[] insertAfterFirstSegment(byte[] jpeg, byte[] inserted) {
    int i = 2;
    int length = ((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF);
    int insertAt = i + 2 + length;
    byte[] result = new byte[jpeg.length + inserted.length];
    System.arraycopy(jpeg, 0, result, 0, insertAt);
    System.arraycopy(inserted, 0, result, insertAt, inserted.length);
    System.arraycopy(jpeg, insertAt, result, insertAt + inserted.length, jpeg.length - insertAt);
    return result;
  }

  @Test
  @DisplayName("깨진 이미지는 원본만 저장되고 loadThumbnail은 원본을 준다")
  void brokenImageOnlyStoresOriginal() throws Exception {
    StoredFile stored = storage.save(file("a.png", ImageBytes.PNG));

    assertThat(fileCount()).isEqualTo(1);
    assertThat(storage.loadThumbnail(stored.storedName()).getInputStream().readAllBytes())
        .isEqualTo(ImageBytes.PNG);
  }

  @Test
  @DisplayName("5,000만 화소를 넘는 PNG는 읽을 수 있어도 원본만 저장한다")
  void overPixelLimitOnlyStoresOriginal() throws Exception {
    byte[] huge =
        TestImages.encode(new BufferedImage(10_000, 5_001, BufferedImage.TYPE_BYTE_BINARY), "png");

    StoredFile stored = storage.save(file("huge.png", huge));

    assertThat(Files.exists(dir.resolve(stored.storedName()))).isTrue();
    assertThat(Files.exists(dir.resolve(stored.storedName() + "-thumb"))).isFalse();
    assertThat(ThumbnailMaker.exceedsPixelLimit(10_000, 5_001)).isTrue();
    assertThat(ThumbnailMaker.exceedsPixelLimit(10_000, 5_000)).isFalse();
  }

  @Test
  @DisplayName("한 변이 20,000px을 넘는 PNG는 원본만 저장하고 20,000px는 썸네일을 만든다")
  void sideLimitOnlySkipsOverLimit() throws Exception {
    byte[] tooWide =
        TestImages.encode(new BufferedImage(20_001, 10, BufferedImage.TYPE_INT_RGB), "png");

    StoredFile over = storage.save(file("wide.png", tooWide));

    assertThat(Files.exists(dir.resolve(over.storedName()))).isTrue();
    assertThat(Files.exists(dir.resolve(over.storedName() + "-thumb"))).isFalse();

    byte[] atLimit =
        TestImages.encode(new BufferedImage(20_000, 10, BufferedImage.TYPE_INT_RGB), "png");
    StoredFile allowed = storage.save(file("limit.png", atLimit));

    assertThat(Files.exists(dir.resolve(allowed.storedName() + "-thumb"))).isTrue();
  }

  @Test
  @DisplayName("ImageIO로 만든 progressive JPEG는 썸네일이 생긴다")
  void progressiveJpegHasThumbnail() throws Exception {
    byte[] original = TestImages.progressiveJpeg(1200, 800);
    assertThat(scanCount(original)).isGreaterThan(1);

    StoredFile stored = storage.save(file("progressive.jpg", original));

    Path thumb = dir.resolve(stored.storedName() + "-thumb");
    assertThat(Files.exists(thumb)).isTrue();
    assertThat(read(thumb).getWidth()).isEqualTo(256);
  }

  @Test
  @DisplayName("JPEG의 화소 수 x 스캔 수가 2억을 넘으면 원본만 저장한다")
  void scanLimitOnlyStoresOriginal() throws Exception {
    byte[] repeated = repeatLastScan(TestImages.progressiveJpeg(2000, 2000), 60);
    assertThat(scanCount(repeated) * 4_000_000L).isGreaterThan(200_000_000L);

    StoredFile stored = storage.save(file("scans.jpg", repeated));

    assertThat(Files.exists(dir.resolve(stored.storedName()))).isTrue();
    assertThat(Files.exists(dir.resolve(stored.storedName() + "-thumb"))).isFalse();
  }

  @Test
  @DisplayName("delete는 원본과 썸네일을 모두 지운다")
  void deleteRemovesOriginalAndThumbnail() throws Exception {
    StoredFile stored = storage.save(file("a.jpg", TestImages.jpeg(1200, 800)));
    assertThat(Files.exists(dir.resolve(stored.storedName()))).isTrue();
    assertThat(Files.exists(dir.resolve(stored.storedName() + "-thumb"))).isTrue();

    storage.delete(stored.storedName());

    assertThat(Files.exists(dir.resolve(stored.storedName()))).isFalse();
    assertThat(Files.exists(dir.resolve(stored.storedName() + "-thumb"))).isFalse();
  }

  @Test
  @DisplayName("JPEG의 스캔이 100개를 넘으면 화소 수가 적어도 원본만 저장하고 100개는 썸네일을 만든다")
  void scanCountLimitOnlySkipsOverLimit() throws Exception {
    byte[] small = TestImages.progressiveJpeg(300, 200);
    byte[] atLimit = repeatLastScan(small, 100 - scanCount(small));
    byte[] overLimit = repeatLastScan(small, 101 - scanCount(small));
    assertThat(scanCount(atLimit)).isEqualTo(100);
    assertThat(scanCount(overLimit)).isEqualTo(101);

    StoredFile allowed = storage.save(file("limit.jpg", atLimit));
    StoredFile over = storage.save(file("over.jpg", overLimit));

    assertThat(Files.exists(dir.resolve(allowed.storedName() + "-thumb"))).isTrue();
    assertThat(Files.exists(dir.resolve(over.storedName()))).isTrue();
    assertThat(Files.exists(dir.resolve(over.storedName() + "-thumb"))).isFalse();
  }

  @Test
  @DisplayName("원본 삭제가 IOException이어도 썸네일은 지우고 UncheckedIOException을 던진다")
  void originalDeleteFailureStillDeletesThumbnail() throws Exception {
    StoredFile stored = storage.save(file("a.jpg", TestImages.jpeg(1200, 800)));
    LocalFileStorage failing =
        new LocalFileStorage(dir.toString()) {
          @Override
          void deleteFile(Path path) throws IOException {
            if (!path.getFileName().toString().endsWith("-thumb")) {
              throw new IOException("원본 삭제 실패");
            }
            super.deleteFile(path);
          }
        };

    assertThatThrownBy(() -> failing.delete(stored.storedName()))
        .isInstanceOf(UncheckedIOException.class);
    assertThat(Files.exists(dir.resolve(stored.storedName()))).isTrue();
    assertThat(Files.exists(dir.resolve(stored.storedName() + "-thumb"))).isFalse();
  }

  @Test
  @DisplayName("썸네일 삭제가 IOException이어도 원본은 지우고 UncheckedIOException을 던진다")
  void thumbnailDeleteFailureStillDeletesOriginal() throws Exception {
    StoredFile stored = storage.save(file("a.jpg", TestImages.jpeg(1200, 800)));
    LocalFileStorage failing =
        new LocalFileStorage(dir.toString()) {
          @Override
          void deleteFile(Path path) throws IOException {
            if (path.getFileName().toString().endsWith("-thumb")) {
              throw new IOException("썸네일 삭제 실패");
            }
            super.deleteFile(path);
          }
        };

    assertThatThrownBy(() -> failing.delete(stored.storedName()))
        .isInstanceOf(UncheckedIOException.class);
    assertThat(Files.exists(dir.resolve(stored.storedName()))).isFalse();
    assertThat(Files.exists(dir.resolve(stored.storedName() + "-thumb"))).isTrue();
  }

  @Test
  @DisplayName("업로드 디렉터리에 -thumb 파일이 있어도 빈 저장 이름은 404이고 그 파일을 지우지 않는다")
  void emptyStoredNameDoesNotTouchThumbnail() throws Exception {
    Path stray = dir.resolve("-thumb");
    Files.write(stray, ImageBytes.PNG);

    assertThatThrownBy(() -> storage.loadThumbnail(""))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    storage.delete("");

    assertThat(Files.exists(stray)).isTrue();
  }

  @Test
  @DisplayName("썸네일을 쓰다가 실패하면 원본도 남지 않는다")
  void thumbnailWriteFailureRemovesOriginal() throws Exception {
    LocalFileStorage failing =
        new LocalFileStorage(dir.toString()) {
          private int calls;

          @Override
          void write(OutputStream out, byte[] content) throws IOException {
            calls++;
            if (calls == 2) throw new IOException("disk full");
            out.write(content);
          }
        };
    ValidatedFile v = failing.validate(file("a.jpg", TestImages.jpeg(1200, 800)));

    assertThatThrownBy(() -> failing.store(v)).isInstanceOf(UncheckedIOException.class);
    assertThat(fileCount()).isZero();
  }

  @Test
  @DisplayName("썸네일 이름이 이미 있는 파일과 겹치면 새로 만든 원본만 지우고 기존 파일은 남긴다")
  void existingThumbnailKeptOnNameCollision() throws Exception {
    Path existingThumb = dir.resolve("taken-thumb");
    Files.write(existingThumb, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1});
    LocalFileStorage colliding =
        new LocalFileStorage(dir.toString()) {
          @Override
          String newStoredName() {
            return "taken";
          }
        };
    ValidatedFile v = colliding.validate(file("a.jpg", TestImages.jpeg(1200, 800)));

    assertThatThrownBy(() -> colliding.store(v))
        .isInstanceOf(UncheckedIOException.class)
        .hasCauseInstanceOf(FileAlreadyExistsException.class);
    assertThat(Files.readAllBytes(existingThumb))
        .isEqualTo(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1});
    assertThat(Files.exists(dir.resolve("taken"))).isFalse();
  }

  @Test
  @DisplayName("업로드 디렉터리 밖 이름과 -thumb 심볼릭 링크는 바깥 파일을 읽지 않는다")
  void thumbnailDoesNotReadOutsideOrSymlink() throws Exception {
    Path nested = Files.createDirectory(dir.resolve("up"));
    byte[] secret = TestImages.jpeg(1200, 800);
    Files.write(dir.resolve("secret"), secret);
    Files.write(dir.resolve("secret-thumb"), secret);
    LocalFileStorage s = new LocalFileStorage(nested.toString());
    assertThatThrownBy(() -> s.loadThumbnail("../secret"))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));

    Files.write(nested.resolve("x"), ImageBytes.PNG);
    Files.createSymbolicLink(nested.resolve("x-thumb"), dir.resolve("secret-thumb"));
    Files.createSymbolicLink(nested.resolve("y-thumb"), dir.resolve("secret-thumb"));

    assertThat(s.loadThumbnail("x").getInputStream().readAllBytes()).isEqualTo(ImageBytes.PNG);
    assertThatThrownBy(() -> s.loadThumbnail("y"))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }

  @Test
  @DisplayName("썸네일이 있으면 loadThumbnail이 썸네일 바이트를 준다")
  void loadsThumbnailWhenPresent() throws Exception {
    StoredFile stored = storage.save(file("a.jpg", TestImages.jpeg(1200, 800)));
    byte[] thumbBytes = Files.readAllBytes(dir.resolve(stored.storedName() + "-thumb"));

    assertThat(storage.loadThumbnail(stored.storedName()).getInputStream().readAllBytes())
        .isEqualTo(thumbBytes);
  }

  private static int scanCount(byte[] content) {
    int count = 0;
    for (int i = 0; i + 1 < content.length; i++) {
      if (content[i] == (byte) 0xFF && content[i + 1] == (byte) 0xDA) count++;
    }
    return count;
  }

  private static byte[] repeatLastScan(byte[] jpeg, int copies) {
    int lastSos = -1;
    for (int i = 0; i + 1 < jpeg.length; i++) {
      if (jpeg[i] == (byte) 0xFF && jpeg[i + 1] == (byte) 0xDA) lastSos = i;
    }
    assertThat(lastSos).isGreaterThanOrEqualTo(0);
    int eoi = jpeg.length - 2;
    while (eoi > lastSos && !(jpeg[eoi] == (byte) 0xFF && jpeg[eoi + 1] == (byte) 0xD9)) eoi--;
    byte[] scan = Arrays.copyOfRange(jpeg, lastSos, eoi);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(jpeg, 0, eoi);
    for (int i = 0; i < copies; i++) out.write(scan, 0, scan.length);
    out.write(jpeg, eoi, jpeg.length - eoi);
    return out.toByteArray();
  }
}
