package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.farmlink.common.file.LocalFileStorage;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.JobFileStartupCleaner;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class JobFileStartupCleanerTest extends IntegrationTestBase {

  private static final String EMAIL = "cleaner-poster@farm.com";
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T00:00:00Z"), ZoneId.of("UTC"));

  @Autowired JdbcTemplate jdbc;
  @Autowired JobMapper jobMapper;
  @Autowired PasswordEncoder encoder;

  @TempDir Path dir;

  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
  private long jobId;
  private LocalFileStorage storage;

  @BeforeEach
  void setUp() {
    long posterId = MemberFixture.insert(jdbc, encoder, EMAIL, "USER", "ACTIVE");
    jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 4, 1)));
    storage = new LocalFileStorage(dir.toString());
    logs.start();
    rootLogger().addAppender(logs);
  }

  @AfterEach
  void cleanUp() {
    rootLogger().detachAppender(logs);
    jdbc.update("DELETE FROM job_post_file");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email = ?", EMAIL);
  }

  @Test
  @DisplayName("[JOB-02] 행이 없는 원본과 썸네일은 orphaned/로 옮기고 행이 있는 원본과 썸네일은 남긴다")
  void movesFilesWithoutRowsAndKeepsFilesWithRows() throws IOException {
    String kept = UUID.randomUUID().toString();
    String removed = UUID.randomUUID().toString();
    writeOriginalAndThumbnail(kept);
    writeOriginalAndThumbnail(removed);
    JobFixture.insertFile(jdbc, jobId, kept);

    cleaner(storage).afterSingletonsInstantiated();

    assertThat(dir.resolve(kept)).exists();
    assertThat(dir.resolve(kept + "-thumb")).exists();
    assertThat(dir.resolve(removed)).doesNotExist();
    assertThat(dir.resolve(removed + "-thumb")).doesNotExist();
    assertThat(orphaned(removed)).exists();
    assertThat(orphaned(removed + "-thumb")).exists();
  }

  @Test
  @DisplayName("[JOB-02] 원본 없이 썸네일만 남은 파일도 orphaned/로 옮긴다")
  void movesLonelyThumbnailWithoutRow() throws IOException {
    String kept = UUID.randomUUID().toString();
    Files.writeString(dir.resolve(kept), "x");
    JobFixture.insertFile(jdbc, jobId, kept);
    String storedName = UUID.randomUUID().toString();
    Files.writeString(dir.resolve(storedName + "-thumb"), "x");

    cleaner(storage).afterSingletonsInstantiated();

    assertThat(dir.resolve(kept)).exists();
    assertThat(dir.resolve(storedName + "-thumb")).doesNotExist();
    assertThat(orphaned(storedName + "-thumb")).exists();
  }

  @Test
  @DisplayName("[JOB-02] 행이 있는 사진이 하나도 없으면 아무것도 옮기지 않고 파일 수를 WARN으로 남긴다")
  void movesNothingWhenNoRowsExistAndWarns() throws IOException {
    String storedName = UUID.randomUUID().toString();
    Files.writeString(dir.resolve(storedName), "x");

    cleaner(storage).afterSingletonsInstantiated();

    assertThat(dir.resolve(storedName)).exists();
    assertThat(dir.resolve("orphaned")).doesNotExist();
    assertThat(events(Level.WARN)).hasSize(1);
    assertThat(events(Level.WARN).get(0).getFormattedMessage()).contains("1");
    assertThat(events(Level.INFO)).isEmpty();
  }

  @Test
  @DisplayName("[JOB-02] 행이 없어도 1시간 안에 바뀐 사진은 root에 남긴다")
  void leavesRecentlyChangedFileWithoutRowInRoot() throws IOException {
    String kept = UUID.randomUUID().toString();
    Files.writeString(dir.resolve(kept), "x");
    JobFixture.insertFile(jdbc, jobId, kept);
    String stale = UUID.randomUUID().toString();
    Files.writeString(dir.resolve(stale), "x");
    String recent = UUID.randomUUID().toString();
    Path recentPath = Files.writeString(dir.resolve(recent), "x");
    Files.setLastModifiedTime(recentPath, FileTime.from(CLOCK.instant()));

    cleaner(storage).afterSingletonsInstantiated();

    assertThat(dir.resolve(kept)).exists();
    assertThat(dir.resolve(stale)).doesNotExist();
    assertThat(orphaned(stale)).exists();
    assertThat(dir.resolve(recent)).exists();
    assertThat(orphaned(recent)).doesNotExist();
  }

  @Test
  @DisplayName("[JOB-02] UUID가 아닌 이름의 파일과 하위 디렉터리는 남긴다")
  void keepsNonUuidFilesAndSubdirectories() throws IOException {
    String kept = UUID.randomUUID().toString();
    Files.writeString(dir.resolve(kept), "x");
    JobFixture.insertFile(jdbc, jobId, kept);
    String stale = UUID.randomUUID().toString();
    Files.writeString(dir.resolve(stale), "x");
    Path other = Files.writeString(dir.resolve("photo.png"), "x");
    Path nested = Files.createDirectory(dir.resolve("nested"));

    cleaner(storage).afterSingletonsInstantiated();

    assertThat(dir.resolve(stale)).doesNotExist();
    assertThat(orphaned(stale)).exists();
    assertThat(other).exists();
    assertThat(nested).isDirectory();
  }

  @Test
  @DisplayName("[JOB-02] 업로드 디렉터리가 없으면 아무것도 하지 않고 끝난다")
  void missingUploadDirectoryEndsQuietly() {
    LocalFileStorage missing = new LocalFileStorage(dir.resolve("missing").toString());

    assertThatCode(() -> cleaner(missing).afterSingletonsInstantiated()).doesNotThrowAnyException();
    assertThat(dir.resolve("missing")).doesNotExist();
  }

  @Test
  @DisplayName("[JOB-02] 파일 하나를 옮기지 못해도 WARN에 이름을 남기고 나머지를 옮긴다")
  void quarantineFailureWarnsAndContinues() throws IOException {
    String kept = UUID.randomUUID().toString();
    Files.writeString(dir.resolve(kept), "x");
    JobFixture.insertFile(jdbc, jobId, kept);
    String failing = UUID.randomUUID().toString();
    String other = UUID.randomUUID().toString();
    Files.writeString(dir.resolve(failing), "x");
    Files.writeString(dir.resolve(other), "x");
    LocalFileStorage failingStorage =
        new LocalFileStorage(dir.toString()) {
          @Override
          public void quarantine(String storedName) {
            if (storedName.equals(failing)) {
              throw new IllegalStateException("이동 실패");
            }
            super.quarantine(storedName);
          }
        };

    cleaner(failingStorage).afterSingletonsInstantiated();

    assertThat(dir.resolve(failing)).exists();
    assertThat(orphaned(failing)).doesNotExist();
    assertThat(dir.resolve(other)).doesNotExist();
    assertThat(orphaned(other)).exists();
    assertThat(events(Level.WARN)).hasSize(1);
    assertThat(events(Level.WARN).get(0).getFormattedMessage()).contains(failing);
    assertThat(events(Level.INFO)).hasSize(1);
  }

  private JobFileStartupCleaner cleaner(LocalFileStorage fileStorage) {
    return new JobFileStartupCleaner(fileStorage, jobMapper, CLOCK);
  }

  private Path orphaned(String name) {
    return dir.resolve("orphaned").resolve(name);
  }

  private void writeOriginalAndThumbnail(String storedName) throws IOException {
    Files.writeString(dir.resolve(storedName), "x");
    Files.writeString(dir.resolve(storedName + "-thumb"), "x");
  }

  private List<ILoggingEvent> events(Level level) {
    return logs.list.stream()
        .filter(event -> event.getLevel() == level)
        .filter(event -> event.getLoggerName().equals(JobFileStartupCleaner.class.getName()))
        .toList();
  }

  private Logger rootLogger() {
    return (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
  }
}
