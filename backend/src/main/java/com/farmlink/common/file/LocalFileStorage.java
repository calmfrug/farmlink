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
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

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
  private static final String THUMBNAIL_SUFFIX = "-thumb";
  private static final String ORPHANED_DIRECTORY = "orphaned";

  private static final long MIN_FREE_BYTES = 1024L * 1024 * 1024;

  private final Path root;
  private final long minFreeBytes;
  private final ThumbnailMaker thumbnailMaker = new ThumbnailMaker();

  @Autowired
  public LocalFileStorage(@Value("${farmlink.upload-dir}") String uploadDir) {
    this(uploadDir, MIN_FREE_BYTES);
  }

  LocalFileStorage(String uploadDir, long minFreeBytes) {
    this.root = Path.of(uploadDir).toAbsolutePath().normalize();
    this.minFreeBytes = minFreeBytes;
  }

  @Override
  public boolean lowOnSpace() {
    try {
      Files.createDirectories(root);
      return Files.getFileStore(root).getUsableSpace() < minFreeBytes;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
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
    byte[] cleaned = PhotoMetadataCleaner.clean(content, byExtension);
    byte[] thumbnail = thumbnailMaker.make(cleaned, byExtension).orElse(null);
    return new ValidatedFile(originalName, byExtension, cleaned, thumbnail);
  }

  @Override
  public StoredFile store(ValidatedFile file) {
    String storedName = newStoredName();
    try {
      Files.createDirectories(root);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    Path path = root.resolve(storedName);
    Path thumbnailPath = root.resolve(storedName + THUMBNAIL_SUFFIX);
    byte[] thumbnail = file.thumbnail().orElse(null);
    boolean originalCreated = false;
    boolean thumbnailCreated = false;
    try {
      try (OutputStream out = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW)) {
        originalCreated = true;
        write(out, file.content());
      }
      if (thumbnail != null) {
        try (OutputStream out =
            Files.newOutputStream(thumbnailPath, StandardOpenOption.CREATE_NEW)) {
          thumbnailCreated = true;
          write(out, thumbnail);
        }
      }
    } catch (IOException e) {
      deleteCreated(path, originalCreated, e);
      deleteCreated(thumbnailPath, thumbnailCreated, e);
      throw new UncheckedIOException(e);
    }
    return new StoredFile(file.originalName(), storedName, file.contentType(), file.sizeBytes());
  }

  private static void deleteCreated(Path path, boolean created, IOException cause) {
    if (!created) return;
    try {
      Files.deleteIfExists(path);
    } catch (IOException suppressed) {
      cause.addSuppressed(suppressed);
    }
  }

  String newStoredName() {
    return UUID.randomUUID().toString();
  }

  void write(OutputStream out, byte[] content) throws IOException {
    out.write(content);
  }

  @Override
  public Resource load(String storedName) {
    Path path = resolveInside(storedName);
    if (path == null || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return new FileSystemResource(path);
  }

  @Override
  public Resource loadThumbnail(String storedName) {
    Path thumbnail = resolveThumbnail(storedName);
    if (thumbnail != null && Files.isRegularFile(thumbnail, LinkOption.NOFOLLOW_LINKS)) {
      return new FileSystemResource(thumbnail);
    }
    return load(storedName);
  }

  @Override
  public void delete(String storedName) {
    RuntimeException failure = null;
    try {
      deletePath(resolveInside(storedName));
    } catch (RuntimeException e) {
      failure = e;
    }
    Path thumbnail = resolveThumbnail(storedName);
    if (thumbnail != null) {
      try {
        deletePath(thumbnail);
      } catch (RuntimeException e) {
        if (failure == null) {
          failure = e;
        } else {
          failure.addSuppressed(e);
        }
      }
    }
    if (failure != null) throw failure;
  }

  @Override
  public void quarantine(String storedName) {
    RuntimeException failure = null;
    try {
      quarantinePath(resolveInside(storedName));
    } catch (RuntimeException e) {
      failure = e;
    }
    Path thumbnail = resolveThumbnail(storedName);
    if (thumbnail != null) {
      try {
        quarantinePath(thumbnail);
      } catch (RuntimeException e) {
        if (failure == null) {
          failure = e;
        } else {
          failure.addSuppressed(e);
        }
      }
    }
    if (failure != null) throw failure;
  }

  @Override
  public List<String> storedNamesUnchangedSince(Instant cutoff) {
    if (!Files.isDirectory(root)) {
      return List.of();
    }
    Set<String> names = new LinkedHashSet<>();
    try (Stream<Path> paths = Files.list(root)) {
      paths
          .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
          .forEach(path -> {
            String fileName = path.getFileName().toString();
            String base = stripThumbnailSuffix(fileName);
            if (isUuid(base)) {
              names.add(base);
            }
          });
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    List<String> unchanged = new ArrayList<>();
    for (String name : names) {
      if (unchangedSince(name, cutoff) && unchangedSince(name + THUMBNAIL_SUFFIX, cutoff)) {
        unchanged.add(name);
      }
    }
    return unchanged;
  }

  private boolean unchangedSince(String fileName, Instant cutoff) {
    Path path = root.resolve(fileName);
    if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
      return true;
    }
    try {
      FileTime modified = Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS);
      return modified.toInstant().isBefore(cutoff);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private void quarantinePath(Path path) {
    if (path == null || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return;
    try {
      Path orphaned = root.resolve(ORPHANED_DIRECTORY);
      Files.createDirectories(orphaned);
      Files.move(path, orphaned.resolve(path.getFileName()));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String stripThumbnailSuffix(String fileName) {
    return fileName.endsWith(THUMBNAIL_SUFFIX)
        ? fileName.substring(0, fileName.length() - THUMBNAIL_SUFFIX.length())
        : fileName;
  }

  private static boolean isUuid(String value) {
    try {
      return UUID.fromString(value).toString().equals(value);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  void deleteFile(Path path) throws IOException {
    Files.deleteIfExists(path);
  }

  private void deletePath(Path path) {
    if (path == null || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return;
    try {
      deleteFile(path);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private Path resolveThumbnail(String storedName) {
    if (resolveInside(storedName) == null) return null;
    return resolveInside(storedName + THUMBNAIL_SUFFIX);
  }

  private Path resolveInside(String storedName) {
    if (storedName == null || storedName.isBlank()) return null;
    try {
      Path path = root.resolve(storedName).normalize();
      return root.equals(path.getParent()) ? path : null;
    } catch (InvalidPathException e) {
      return null;
    }
  }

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
