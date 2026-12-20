package com.farmlink.common.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalFileStorageStoredNamesTest {

  @TempDir Path dir;

  @Test
  @DisplayName("업로드 디렉터리의 UUID와 UUID-thumb 일반 파일만 원본 이름으로 중복 없이 돌려준다")
  void returnsUniqueStoredNamesFromUuidFilesAndThumbnails() throws IOException {
    String first = UUID.randomUUID().toString();
    String second = UUID.randomUUID().toString();
    String third = UUID.randomUUID().toString();
    Files.writeString(dir.resolve(first), "x");
    Files.writeString(dir.resolve(first + "-thumb"), "x");
    Files.writeString(dir.resolve(second + "-thumb"), "x");
    Files.writeString(dir.resolve("photo.png"), "x");
    Files.createDirectory(dir.resolve(third));
    Files.createSymbolicLink(dir.resolve(UUID.randomUUID().toString()), dir.resolve(first));

    LocalFileStorage storage = new LocalFileStorage(dir.toString());

    assertThat(storage.storedNames()).containsExactlyInAnyOrder(first, second);
  }

  @Test
  @DisplayName("업로드 디렉터리가 없으면 빈 목록을 돌려준다")
  void missingDirectoryReturnsEmptyList() {
    LocalFileStorage storage = new LocalFileStorage(dir.resolve("missing").toString());

    assertThat(storage.storedNames()).isEmpty();
  }
}
