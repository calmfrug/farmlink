package com.farmlink.common.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalFileStorageStoredNamesTest {

  private static final Instant CUTOFF = Instant.parse("2031-04-01T00:00:00Z");
  private static final FileTime OLD = FileTime.from(CUTOFF.minusSeconds(60));
  private static final FileTime RECENT = FileTime.from(CUTOFF.plusSeconds(60));

  @TempDir Path dir;

  @Test
  @DisplayName("업로드 디렉터리의 UUID와 UUID-thumb 일반 파일만 원본 이름으로 중복 없이 돌려준다")
  void returnsUniqueStoredNamesFromUuidFilesAndThumbnails() throws IOException {
    String first = UUID.randomUUID().toString();
    String second = UUID.randomUUID().toString();
    String third = UUID.randomUUID().toString();
    write(first, OLD);
    write(first + "-thumb", OLD);
    write(second + "-thumb", OLD);
    write("photo.png", OLD);
    Files.createDirectory(dir.resolve(third));
    Files.createSymbolicLink(dir.resolve(UUID.randomUUID().toString()), dir.resolve(first));

    LocalFileStorage storage = new LocalFileStorage(dir.toString());

    assertThat(storage.storedNamesUnchangedSince(CUTOFF)).containsExactlyInAnyOrder(first, second);
  }

  @Test
  @DisplayName("cutoff 이후에 바뀐 원본은 목록에서 빠진다")
  void excludesOriginalChangedAfterCutoff() throws IOException {
    String old = UUID.randomUUID().toString();
    String recent = UUID.randomUUID().toString();
    write(old, OLD);
    write(recent, RECENT);

    LocalFileStorage storage = new LocalFileStorage(dir.toString());

    assertThat(storage.storedNamesUnchangedSince(CUTOFF)).containsExactly(old);
  }

  @Test
  @DisplayName("원본이 오래됐어도 썸네일이 cutoff 이후에 바뀌었으면 목록에서 빠진다")
  void excludesWhenThumbnailChangedAfterCutoff() throws IOException {
    String old = UUID.randomUUID().toString();
    String recent = UUID.randomUUID().toString();
    write(old, OLD);
    write(old + "-thumb", OLD);
    write(recent, OLD);
    write(recent + "-thumb", RECENT);

    LocalFileStorage storage = new LocalFileStorage(dir.toString());

    assertThat(storage.storedNamesUnchangedSince(CUTOFF)).containsExactly(old);
  }

  @Test
  @DisplayName("orphaned/ 안의 파일은 목록에 없다")
  void ignoresOrphanedDirectory() throws IOException {
    Path orphaned = Files.createDirectory(dir.resolve("orphaned"));
    write(orphaned.resolve(UUID.randomUUID().toString()), OLD);

    LocalFileStorage storage = new LocalFileStorage(dir.toString());

    assertThat(storage.storedNamesUnchangedSince(CUTOFF)).isEmpty();
  }

  @Test
  @DisplayName("업로드 디렉터리가 없으면 빈 목록을 돌려준다")
  void missingDirectoryReturnsEmptyList() {
    LocalFileStorage storage = new LocalFileStorage(dir.resolve("missing").toString());

    assertThat(storage.storedNamesUnchangedSince(CUTOFF)).isEmpty();
  }

  @Test
  @DisplayName("quarantine은 원본과 썸네일을 orphaned/로 옮기고 root에는 남지 않는다")
  void quarantineMovesOriginalAndThumbnail() throws IOException {
    String storedName = UUID.randomUUID().toString();
    write(storedName, OLD);
    write(storedName + "-thumb", OLD);
    LocalFileStorage storage = new LocalFileStorage(dir.toString());

    storage.quarantine(storedName);

    assertThat(dir.resolve(storedName)).doesNotExist();
    assertThat(dir.resolve(storedName + "-thumb")).doesNotExist();
    assertThat(dir.resolve("orphaned").resolve(storedName)).exists();
    assertThat(dir.resolve("orphaned").resolve(storedName + "-thumb")).exists();
  }

  @Test
  @DisplayName("썸네일만 있어도 quarantine이 orphaned/로 옮긴다")
  void quarantineMovesLonelyThumbnail() throws IOException {
    String storedName = UUID.randomUUID().toString();
    write(storedName + "-thumb", OLD);
    LocalFileStorage storage = new LocalFileStorage(dir.toString());

    storage.quarantine(storedName);

    assertThat(dir.resolve(storedName + "-thumb")).doesNotExist();
    assertThat(dir.resolve("orphaned").resolve(storedName + "-thumb")).exists();
  }

  private void write(String name, FileTime time) throws IOException {
    write(dir.resolve(name), time);
  }

  private void write(Path path, FileTime time) throws IOException {
    Files.writeString(path, "x");
    Files.setLastModifiedTime(path, time);
  }
}
