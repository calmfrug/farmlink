package com.farmlink.common.file;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/** 로컬 디스크 구현. 파일은 farmlink.upload-dir 바로 아래에 UUID 이름으로 둔다. 원본 이름은 경로에 쓰지 않는다. */
@Component
public class LocalFileStorage implements FileStorage {

  private static final String JPEG = "image/jpeg";
  private static final String PNG = "image/png";
  private static final Map<String, String> TYPE_BY_EXTENSION =
      Map.of("jpg", JPEG, "jpeg", JPEG, "png", PNG);
  private static final byte[] JPEG_SIGNATURE = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
  private static final byte[] PNG_SIGNATURE = {
    (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
  };

  private static final int MAX_NAME_LENGTH = 255;

  private final Path root;

  public LocalFileStorage(@Value("${farmlink.upload-dir}") String uploadDir) {
    this.root = Path.of(uploadDir).toAbsolutePath().normalize();
  }

  @Override
  public ValidatedFile validate(MultipartFile file) {
    String originalName = baseName(file.getOriginalFilename());
    String byExtension = TYPE_BY_EXTENSION.get(extensionOf(originalName));
    byte[] content = read(file);
    if (originalName.codePointCount(0, originalName.length()) > MAX_NAME_LENGTH
        || byExtension == null
        || content.length == 0
        || !byExtension.equals(typeOf(content))) {
      throw new BusinessException(ErrorCode.FILE_INVALID);
    }
    return new ValidatedFile(originalName, byExtension, content);
  }

  @Override
  public StoredFile store(ValidatedFile file) {
    String storedName = UUID.randomUUID().toString();
    try {
      Files.createDirectories(root);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    Path path = root.resolve(storedName);
    try (OutputStream out = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW)) {
      write(out, file.content());
    } catch (IOException e) {
      try {
        Files.deleteIfExists(path);
      } catch (IOException suppressed) {
        e.addSuppressed(suppressed);
      }
      throw new UncheckedIOException(e);
    }
    return new StoredFile(file.originalName(), storedName, file.contentType(), file.sizeBytes());
  }

  /** 테스트가 쓰기 실패를 만들 수 있게 분리했다. */
  void write(OutputStream out, byte[] content) throws IOException {
    out.write(content);
  }

  @Override
  public Resource load(String storedName) {
    Path path = resolveInside(storedName);
    if (path == null || !Files.isRegularFile(path)) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return new FileSystemResource(path);
  }

  @Override
  public void delete(String storedName) {
    Path path = resolveInside(storedName);
    if (path == null || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return;
    try {
      Files.deleteIfExists(path);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** 정규화한 경로가 업로드 디렉터리 바로 아래 파일일 때만 돌려준다. */
  private Path resolveInside(String storedName) {
    if (storedName == null || storedName.isBlank()) return null;
    try {
      Path path = root.resolve(storedName).normalize();
      return root.equals(path.getParent()) ? path : null;
    } catch (InvalidPathException e) {
      return null;
    }
  }

  /** 받은 이름의 마지막 /·\\ 뒤 부분. */
  private static String baseName(String originalName) {
    if (originalName == null) return "";
    int slash = Math.max(originalName.lastIndexOf('/'), originalName.lastIndexOf('\\'));
    return originalName.substring(slash + 1);
  }

  private static String extensionOf(String name) {
    int dot = name.lastIndexOf('.');
    return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }

  private static byte[] read(MultipartFile file) {
    try (InputStream in = file.getInputStream()) {
      return in.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String typeOf(byte[] content) {
    if (startsWith(content, JPEG_SIGNATURE)) return JPEG;
    if (startsWith(content, PNG_SIGNATURE)) return PNG;
    return null;
  }

  private static boolean startsWith(byte[] content, byte[] signature) {
    if (content.length < signature.length) return false;
    for (int i = 0; i < signature.length; i++) {
      if (content[i] != signature[i]) return false;
    }
    return true;
  }
}
