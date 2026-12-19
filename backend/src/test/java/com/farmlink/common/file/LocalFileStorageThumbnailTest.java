package com.farmlink.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.support.ImageBytes;
import com.farmlink.support.TestImages;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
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
}
