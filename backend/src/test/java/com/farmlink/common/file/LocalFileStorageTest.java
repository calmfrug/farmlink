package com.farmlink.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.support.TestImages;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;

class LocalFileStorageTest {

  static final byte[] JPEG_BYTES = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00};
  static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};
  static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3};
  static final byte[] GIF = "GIF89a....".getBytes(StandardCharsets.US_ASCII);
  static final byte[] WEBP = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII);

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

  private void assertFileInvalid(String name, byte[] content) throws IOException {
    assertThatThrownBy(() -> storage.save(file(name, content)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FILE_INVALID));
    assertThat(fileCount()).isZero();
  }

  @Test
  @DisplayName("[JOB-02] 업로드 디렉터리 파일 시스템의 남은 공간이 기준보다 적으면 lowOnSpace가 true이고, 기준이 0이면 false다")
  void lowOnSpaceComparesUsableSpace() {
    assertThat(new LocalFileStorage(dir.toString(), Long.MAX_VALUE).lowOnSpace()).isTrue();
    assertThat(new LocalFileStorage(dir.toString(), 0).lowOnSpace()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"a.png", "a.jpg", "a.jpeg"})
  @DisplayName("정상 png·jpg·jpeg는 UUID 이름으로 저장되고 크기와 원본 이름이 같다")
  void saveOk(String name) throws Exception {
    byte[] content = name.endsWith("png") ? PNG : JPEG;

    StoredFile stored = storage.save(file(name, content));

    assertThat(UUID.fromString(stored.storedName())).isNotNull();
    assertThat(Files.readAllBytes(dir.resolve(stored.storedName()))).isEqualTo(content);
    assertThat(stored.sizeBytes()).isEqualTo(content.length);
    assertThat(stored.originalName()).isEqualTo(name);
  }

  @ParameterizedTest
  @ValueSource(strings = {"a.PNG", "a.JPG", "a.Jpeg"})
  @DisplayName("확장자 대소문자는 무시한다")
  void extensionCaseInsensitive(String name) {
    byte[] content = name.toLowerCase().endsWith("png") ? PNG : JPEG;

    StoredFile stored = storage.save(file(name, content));

    assertThat(stored.storedName()).isNotBlank();
  }

  @Test
  @DisplayName("content type은 시그니처로 판정한다: jpeg는 image/jpeg, png는 image/png")
  void contentTypeBySignature() {
    assertThat(storage.save(file("a.jpeg", JPEG)).contentType()).isEqualTo("image/jpeg");
    assertThat(storage.save(file("a.png", PNG)).contentType()).isEqualTo("image/png");
  }

  @Test
  @DisplayName("요청 Content-Type이 image/jpeg여도 png 시그니처면 image/png다")
  void headerIgnored() {
    MockMultipartFile f = new MockMultipartFile("file", "a.png", "image/jpeg", PNG);

    assertThat(storage.save(f).contentType()).isEqualTo("image/png");
  }

  @Test
  @DisplayName("webp는 400 FILE_INVALID다")
  void webp() throws Exception {
    assertFileInvalid("a.webp", WEBP);
  }

  @Test
  @DisplayName("원본 이름 ../../evil.png는 업로드 디렉터리 안에만 UUID 이름으로 저장된다")
  void pathTraversalName() throws Exception {
    Path nested = Files.createDirectory(dir.resolve("up"));
    LocalFileStorage s = new LocalFileStorage(nested.toString());

    StoredFile stored = s.save(file("../../evil.png", PNG));

    assertThat(stored.originalName()).isEqualTo("evil.png");
    assertThat(stored.storedName()).doesNotContain("evil").doesNotContain("/");
    assertThat(Files.exists(nested.resolve(stored.storedName()))).isTrue();
    assertThat(Files.exists(dir.resolve("evil.png"))).isFalse();
    assertThat(Files.exists(dir.getParent().resolve("evil.png"))).isFalse();
    try (Stream<Path> st = Files.list(nested)) {
      assertThat(st.count()).isEqualTo(1);
    }
  }

  @Test
  @DisplayName("확장자는 jpg인데 시그니처가 png면 400 FILE_INVALID다")
  void extensionSignatureMismatch() throws Exception {
    assertFileInvalid("a.jpg", PNG);
  }

  @Test
  @DisplayName("확장자는 png인데 내용이 png가 아니면(텍스트, 반대 시그니처) 400 FILE_INVALID다")
  void textContent() throws Exception {
    assertFileInvalid("a.png", "hello world".getBytes(StandardCharsets.UTF_8));
    assertFileInvalid("a.png", JPEG);
  }

  @Test
  @DisplayName("검사에 걸리는 파일은 업로드 디렉터리에 아무것도 만들지 않는다")
  void nothingWrittenOnReject() throws Exception {
    assertFileInvalid("a.png", "x".getBytes(StandardCharsets.UTF_8));
    assertFileInvalid("a.gif", GIF);
  }

  @Test
  @DisplayName("gif는 400 FILE_INVALID다")
  void gif() throws Exception {
    assertFileInvalid("a.gif", GIF);
  }

  @Test
  @DisplayName("확장자 없는 파일은 400 FILE_INVALID다")
  void noExtension() throws Exception {
    assertFileInvalid("image", PNG);
    assertFileInvalid("image.", PNG);
    assertFileInvalid(null, PNG);
  }

  @Test
  @DisplayName("0바이트 파일은 400 FILE_INVALID다")
  void empty() throws Exception {
    assertFileInvalid("a.png", new byte[0]);
  }

  @Test
  @DisplayName("validate만 부르면 아무것도 저장하지 않고, store가 저장한다")
  void validateThenStore() throws Exception {
    MockMultipartFile f = file("a.png", PNG);

    ValidatedFile v = storage.validate(f);
    assertThat(fileCount()).isZero();
    assertThat(v.contentType()).isEqualTo("image/png");

    StoredFile stored = storage.store(v);
    assertThat(fileCount()).isEqualTo(1);
    assertThat(stored.contentType()).isEqualTo("image/png");
  }

  @Test
  @DisplayName("메타데이터를 지운 바이트로 저장하고 sizeBytes는 저장한 크기다")
  void stripsMetadataAndReportsStoredSize() throws Exception {
    byte[] withMetadata = insertAfterFirstSegment(TestImages.jpeg(64, 48), metadataApp1());

    StoredFile stored = storage.save(file("a.jpg", withMetadata));

    byte[] saved = Files.readAllBytes(dir.resolve(stored.storedName()));
    assertThat(contains(saved, "GPS-SECRET-MARKER".getBytes(StandardCharsets.US_ASCII))).isFalse();
    assertThat(stored.sizeBytes()).isEqualTo(saved.length);
    assertThat(saved.length).isLessThan(withMetadata.length);
  }

  @Test
  @DisplayName("저장한 파일을 load로 읽고 delete로 지운다")
  void loadAndDelete() throws Exception {
    StoredFile stored = storage.save(file("a.png", PNG));

    assertThat(storage.load(stored.storedName()).getInputStream().readAllBytes()).isEqualTo(PNG);
    storage.delete(stored.storedName());

    assertThat(Files.exists(dir.resolve(stored.storedName()))).isFalse();
  }

  @Test
  @DisplayName("업로드 디렉터리 밖을 가리키는 저장 이름은 load로 읽지도 delete로 지우지도 못한다")
  void outsideDirectory() throws Exception {
    Path nested = Files.createDirectory(dir.resolve("up"));
    Path outside = dir.resolve("x");
    Files.write(outside, PNG);
    LocalFileStorage s = new LocalFileStorage(nested.toString());

    assertThatThrownBy(() -> s.load("../x"))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    s.delete("../x");

    assertThat(Files.exists(outside)).isTrue();
  }

  @Test
  @DisplayName("원본 이름은 마지막 /·\\ 뒤 부분이다")
  void originalNameIsLastSegment() {
    assertThat(storage.validate(file("a\\b/c.png", PNG)).originalName()).isEqualTo("c.png");
    assertThat(storage.validate(file("x\\y.png", PNG)).originalName()).isEqualTo("y.png");
  }

  @Test
  @DisplayName("원본 이름이 255자면 통과하고 256자면 400 FILE_INVALID다")
  void originalNameLength() throws Exception {
    assertThat(storage.validate(file("a".repeat(251) + ".png", PNG)).originalName()).hasSize(255);
    assertFileInvalid("a".repeat(252) + ".png", PNG);
  }

  @Test
  @DisplayName("원본 이름 길이는 코드 포인트로 센다: 이모지 251개 + .png(255자)는 통과, 252개는 실패")
  void originalNameLengthCodePoints() throws Exception {
    String emoji = "\uD83D\uDE00";
    assertThat(storage.validate(file(emoji.repeat(251) + ".png", PNG)).originalName())
        .hasSize(251 * 2 + 4);
    assertFileInvalid(emoji.repeat(252) + ".png", PNG);
  }

  @Test
  @DisplayName("길이는 경로 부분을 뺀 원본 이름으로 센다")
  void originalNameLengthIgnoresPath() {
    String name = "d/".repeat(200) + "a".repeat(251) + ".png";

    assertThat(storage.validate(file(name, PNG)).originalName()).hasSize(255);
  }

  @Test
  @DisplayName("쓰다가 실패하면 덜 쓴 파일을 지우고 예외를 다시 던진다")
  void partialWriteRemoved() throws Exception {
    LocalFileStorage failing =
        new LocalFileStorage(dir.toString()) {
          @Override
          void write(java.io.OutputStream out, byte[] content) throws IOException {
            out.write(content, 0, 2);
            throw new IOException("disk full");
          }
        };
    ValidatedFile v = failing.validate(file("a.png", PNG));

    assertThatThrownBy(() -> failing.store(v)).isInstanceOf(java.io.UncheckedIOException.class);
    assertThat(fileCount()).isZero();
  }

  @Test
  @DisplayName("NUL이 든 저장 이름은 load가 404이고 delete는 아무것도 하지 않는다")
  void invalidPathName() {
    assertThatThrownBy(() -> storage.load("a\0b"))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    storage.delete("a\0b");
  }

  @Test
  @DisplayName("delete는 하위 디렉터리를 지우지 않고 예외도 내지 않는다")
  void deleteIgnoresDirectory() throws Exception {
    Path sub = Files.createDirectory(dir.resolve("sub"));
    Files.write(sub.resolve("f"), PNG);

    storage.delete("sub");

    assertThat(Files.exists(sub.resolve("f"))).isTrue();
  }

  @Test
  @DisplayName("저장 이름이 이미 있는 파일과 겹치면 예외를 던지고 기존 파일은 지우지 않는다")
  void existingFileKeptOnNameCollision() throws Exception {
    Path existing = dir.resolve("taken");
    Files.write(existing, JPEG_BYTES);
    LocalFileStorage colliding =
        new LocalFileStorage(dir.toString()) {
          @Override
          String newStoredName() {
            return "taken";
          }
        };
    ValidatedFile v = colliding.validate(file("a.png", PNG));

    assertThatThrownBy(() -> colliding.store(v))
        .isInstanceOf(UncheckedIOException.class)
        .hasCauseInstanceOf(FileAlreadyExistsException.class);
    assertThat(Files.readAllBytes(existing)).isEqualTo(JPEG_BYTES);
  }

  private static byte[] metadataApp1() {
    byte[] payload = "Exif\0\0GPS-SECRET-MARKER".getBytes(StandardCharsets.US_ASCII);
    byte[] segment = new byte[4 + payload.length];
    segment[0] = (byte) 0xFF;
    segment[1] = (byte) 0xE1;
    int length = payload.length + 2;
    segment[2] = (byte) (length >>> 8);
    segment[3] = (byte) length;
    System.arraycopy(payload, 0, segment, 4, payload.length);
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

  private static boolean contains(byte[] haystack, byte[] needle) {
    outer:
    for (int i = 0; i + needle.length <= haystack.length; i++) {
      for (int j = 0; j < needle.length; j++) {
        if (haystack[i + j] != needle[j]) continue outer;
      }
      return true;
    }
    return false;
  }

  @Test
  @DisplayName("업로드 디렉터리 안의 심볼릭 링크는 load가 따라가지 않고 404다")
  void symlinkNotFollowedOnLoad() throws Exception {
    Path nested = Files.createDirectory(dir.resolve("up"));
    Path outside = dir.resolve("secret");
    Files.write(outside, PNG);
    Files.createSymbolicLink(nested.resolve("link"), outside);
    LocalFileStorage s = new LocalFileStorage(nested.toString());

    assertThatThrownBy(() -> s.load("link"))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }
}
