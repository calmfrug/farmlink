package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.service.JobFileService;
import com.farmlink.support.ImageBytes;
import com.farmlink.support.JobFixture;
import com.farmlink.support.LockProbe;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.TestImages;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLTransientConnectionException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class JobFileCommitTest extends SpyBeansIntegrationTestBase {

  private static final String EMAIL = "commit-poster@farm.com";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired JobFileService jobFileService;

  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
  private long posterId;
  private long jobId;
  private MockHttpSession poster;

  @BeforeEach
  void setUp() throws Exception {
    emptyUploadDir();
    posterId = MemberFixture.insert(jdbc, encoder, EMAIL, "USER", "ACTIVE");
    jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(10)));
    poster = login();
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
  @DisplayName("[JOB-02] validate는 활성 트랜잭션 없이 돈다")
  void validateRunsWithoutTransaction() throws Exception {
    AtomicBoolean active = new AtomicBoolean(true);
    doAnswer(
            invocation -> {
              active.set(TransactionSynchronizationManager.isActualTransactionActive());
              return invocation.callRealMethod();
            })
        .when(fileStorage)
        .validate(any());

    mockMvc.perform(uploadRequest()).andExpect(status().isCreated());

    assertThat(active.get()).isFalse();
  }

  @Test
  @DisplayName("[JOB-02] 파일을 저장하는 동안 다른 트랜잭션이 그 공고를 바로 잠글 수 있다")
  void storeDoesNotHoldJobLock() throws Exception {
    AtomicReference<Throwable> locked = new AtomicReference<>();
    doAnswer(
            invocation -> {
              locked.set(catchThrowable(() -> new LockProbe().assertUnlocked("job_post", jobId)));
              return invocation.callRealMethod();
            })
        .when(fileStorage)
        .store(any());

    mockMvc.perform(uploadRequest()).andExpect(status().isCreated());

    assertThat(locked.get()).isNull();
    assertThat(filesOf()).isEqualTo(1);
    assertThat(diskFiles()).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-02] 파일을 저장한 뒤 잠그기 전에 공고가 HIDDEN이 되면 409이고 원본과 썸네일이 모두 지워진다")
  void hiddenAfterStoreRemovesOriginalAndThumbnail() throws Exception {
    AtomicLong stored = new AtomicLong();
    doAnswer(
            invocation -> {
              Object result = invocation.callRealMethod();
              stored.set(diskFiles());
              jdbc.update(
                  "UPDATE job_post SET status = 'HIDDEN', hidden_reason = '사진이 부족합니다.'"
                      + " WHERE id = ?",
                  jobId);
              return result;
            })
        .when(fileStorage)
        .store(any());

    mockMvc
        .perform(jpegUploadRequest())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(stored.get()).isEqualTo(2);
    assertThat(filesOf()).isZero();
    assertThat(diskFiles()).isZero();
  }

  @Test
  @DisplayName("[JOB-02] 트랜잭션을 시작하지 못하면 저장한 원본과 썸네일이 모두 지워진다")
  void transactionStartFailureRemovesStoredFiles() throws Exception {
    AtomicLong stored = new AtomicLong();
    doAnswer(
            invocation -> {
              stored.set(diskFiles());
              throw noConnection();
            })
        .when(jobService)
        .addFile(any(), any(), any());

    mockMvc
        .perform(jpegUploadRequest())
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

    assertThat(stored.get()).isEqualTo(2);
    assertThat(filesOf()).isZero();
    assertThat(diskFiles()).isZero();
  }

  @Test
  @DisplayName("[JOB-02] 트랜잭션을 시작하지 못한 뒤 파일 삭제도 실패하면 원래 응답이 그대로이고 WARN 로그가 남는다")
  void transactionStartFailureKeepsResponseWhenCleanupFails() throws Exception {
    doThrow(noConnection()).when(jobService).addFile(any(), any(), any());
    doThrow(new IllegalStateException("삭제 실패")).when(fileStorage).delete(any());

    mockMvc
        .perform(uploadRequest())
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

    assertThat(warnings())
        .extracting(ILoggingEvent::getFormattedMessage)
        .anyMatch(message -> message.startsWith("트랜잭션을 시작하지 못한 사진 파일을 지우지 못했습니다."));
    assertThat(diskFiles()).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-02] 커밋하다가 실패해 결과를 알 수 없으면 저장한 파일을 지우지 않는다")
  void commitFailureKeepsStoredFile() throws Exception {
    doThrow(new TransactionSystemException("커밋 실패")).when(jobService).addFile(any(), any(), any());

    mockMvc.perform(uploadRequest()).andExpect(status().isInternalServerError());

    assertThat(diskFiles()).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-02] validate와 잠금 사이에 공고가 HIDDEN이 되면 409이고 행과 디스크 파일이 없다")
  void hiddenBetweenValidateAndLockIsConflict() throws Exception {
    doAnswer(
            invocation -> {
              Object result = invocation.callRealMethod();
              jdbc.update(
                  "UPDATE job_post SET status = 'HIDDEN', hidden_reason = '사진이 부족합니다.'"
                      + " WHERE id = ?",
                  jobId);
              return result;
            })
        .when(fileStorage)
        .validate(any());

    mockMvc
        .perform(uploadRequest())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(filesOf()).isZero();
    assertThat(diskFiles()).isZero();
  }

  @Test
  @DisplayName("[JOB-02] validate와 잠금 사이에 사진이 5장이 되면 400 FILE_INVALID이고 새 파일이 없다")
  void fifthPhotoInsertedBetweenValidateAndLockIsInvalid() throws Exception {
    doAnswer(
            invocation -> {
              Object result = invocation.callRealMethod();
              for (int i = 0; i < 5; i++) {
                JobFixture.insertFile(jdbc, jobId, UUID.randomUUID().toString());
              }
              return result;
            })
        .when(fileStorage)
        .validate(any());

    mockMvc
        .perform(uploadRequest())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("FILE_INVALID"));

    assertThat(filesOf()).isEqualTo(5);
    assertThat(diskFiles()).isZero();
  }

  @Test
  @DisplayName("[JOB-02] 사진이 4장인 공고에 동시에 여러 장을 올려도 5장을 넘지 않고 실패한 파일이 디스크에 남지 않는다")
  void concurrentUploadsNeverExceedFive() throws Exception {
    for (int i = 0; i < 4; i++) {
      JobFixture.insertFile(jdbc, jobId, UUID.randomUUID().toString());
    }
    int threads = 2;
    CountDownLatch entered = new CountDownLatch(threads);
    doAnswer(
            invocation -> {
              entered.countDown();
              entered.await(5, TimeUnit.SECONDS);
              return invocation.callRealMethod();
            })
        .when(fileStorage)
        .validate(any());
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<ErrorCode>> futures = new ArrayList<>();
    try {
      for (int i = 0; i < threads; i++) {
        int index = i;
        futures.add(
            pool.submit(() -> {
              start.await();
              try {
                jobFileService.addFile(
                    jobId,
                    posterId,
                    new MockMultipartFile(
                        "file", "p" + index + ".png", "image/png", ImageBytes.PNG));
                return null;
              } catch (BusinessException e) {
                return e.errorCode();
              }
            }));
      }
      start.countDown();
      int success = 0;
      int invalid = 0;
      for (Future<ErrorCode> future : futures) {
        ErrorCode code = future.get(10, TimeUnit.SECONDS);
        if (code == null) {
          success++;
        } else if (code == ErrorCode.FILE_INVALID) {
          invalid++;
        }
      }

      assertThat(success).isEqualTo(1);
      assertThat(invalid).isEqualTo(threads - 1);
      assertThat(filesOf()).isEqualTo(5);
      assertThat(diskFiles()).isEqualTo(1);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  @DisplayName("[JOB-02] 썸네일 없이 저장하면 INFO 로그에 사진 id가 남는다")
  void logsFileIdWhenThumbnailIsMissing() throws Exception {
    mockMvc.perform(uploadRequest()).andExpect(status().isCreated());
    long fileId =
        jdbc.queryForObject(
            "SELECT id FROM job_post_file WHERE job_post_id = ?", Long.class, jobId);

    assertThat(
            logs.list.stream()
                .filter(event -> event.getLevel() == Level.INFO)
                .filter(event -> event.getLoggerName().startsWith("com.farmlink"))
                .map(ILoggingEvent::getFormattedMessage)
                .anyMatch(message -> message.contains("fileId=" + fileId)))
        .isTrue();
  }

  @Test
  @DisplayName("[JOB-02] 디스크 저장 뒤 job_post_file INSERT가 실패하면 롤백되고 방금 저장한 디스크 파일이 지워진다")
  void insertFailureRemovesStoredFile() throws Exception {
    doThrow(new IllegalStateException("insert 실패")).when(jobMapper).insertFile(any());

    mockMvc.perform(uploadRequest()).andExpect(status().isInternalServerError());

    assertThat(diskFiles()).isZero();
    assertThat(filesOf()).isZero();
  }

  @Test
  @DisplayName("[JOB-02] 업로드 INSERT 실패로 롤백되면 원본과 썸네일이 모두 지워진다")
  void insertFailureRemovesStoredFileAndThumbnail() throws Exception {
    doThrow(new IllegalStateException("insert 실패")).when(jobMapper).insertFile(any());

    mockMvc.perform(jpegUploadRequest()).andExpect(status().isInternalServerError());

    assertThat(diskFiles()).isZero();
    assertThat(filesOf()).isZero();
  }

  @Test
  @DisplayName("[JOB-02] 롤백 뒤 파일 삭제가 실패하면 원래 예외 응답이 그대로이고 WARN 로그가 남는다")
  void cleanupFailureKeepsOriginalResponseAndWarns() throws Exception {
    doThrow(new IllegalStateException("insert 실패")).when(jobMapper).insertFile(any());
    doThrow(new IllegalStateException("삭제 실패")).when(fileStorage).delete(any());

    mockMvc
        .perform(uploadRequest())
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

    assertThat(warnings()).hasSize(1);
    assertThat(diskFiles()).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-02] 사진 1장을 작성자가 삭제하면 204이고 행이 지워지고 커밋 뒤 디스크 파일이 지워진다")
  void deleteRemovesRowAndDiskFileAfterCommit() throws Exception {
    long fileId = storedFile();

    mockMvc.perform(deleteRequest(fileId)).andExpect(status().isNoContent());

    assertThat(filesOf()).isZero();
    assertThat(diskFiles()).isZero();
  }

  @Test
  @DisplayName("[JOB-02] 사진 1장을 작성자가 삭제하면 204이고 커밋 뒤 원본과 썸네일이 모두 지워진다")
  void deleteRemovesOriginalAndThumbnailAfterCommit() throws Exception {
    long fileId = storedFileWithThumbnail();
    assertThat(diskFiles()).isEqualTo(2);

    mockMvc.perform(deleteRequest(fileId)).andExpect(status().isNoContent());

    assertThat(filesOf()).isZero();
    assertThat(diskFiles()).isZero();
  }

  @Test
  @DisplayName("[JOB-02] 삭제 트랜잭션이 롤백되면 디스크 파일이 남는다")
  void rolledBackDeleteKeepsDiskFile() throws Exception {
    long fileId = storedFile();
    doThrow(new IllegalStateException("사진 행 삭제 실패")).when(jobMapper).deleteFile(any());

    mockMvc.perform(deleteRequest(fileId)).andExpect(status().isInternalServerError());

    assertThat(filesOf()).isEqualTo(1);
    assertThat(diskFiles()).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-02] 커밋 뒤 디스크 파일 삭제가 실패해도 204이고 WARN 로그가 남는다")
  void afterCommitDeleteFailureOnlyWarns() throws Exception {
    long fileId = storedFile();
    doThrow(new IllegalStateException("삭제 실패")).when(fileStorage).delete(any());

    mockMvc.perform(deleteRequest(fileId)).andExpect(status().isNoContent());

    assertThat(filesOf()).isZero();
    assertThat(warnings()).hasSize(1);
  }

  private static CannotCreateTransactionException noConnection() {
    return new CannotCreateTransactionException(
        "트랜잭션 시작 실패", new SQLTransientConnectionException("커넥션 없음"));
  }

  private List<ILoggingEvent> warnings() {
    return logs.list.stream()
        .filter(event -> event.getLevel() == Level.WARN)
        .filter(event -> event.getLoggerName().startsWith("com.farmlink"))
        .toList();
  }

  private Logger rootLogger() {
    return (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
  }

  private long storedFile() throws IOException {
    String storedName = UUID.randomUUID().toString();
    Files.write(UPLOAD_DIR.resolve(storedName), ImageBytes.PNG);
    return JobFixture.insertFile(jdbc, jobId, storedName);
  }

  private long storedFileWithThumbnail() throws IOException {
    String storedName = UUID.randomUUID().toString();
    Files.write(UPLOAD_DIR.resolve(storedName), ImageBytes.PNG);
    Files.write(UPLOAD_DIR.resolve(storedName + "-thumb"), ImageBytes.PNG);
    return JobFixture.insertFile(jdbc, jobId, storedName);
  }

  private MockMultipartHttpServletRequestBuilder uploadRequest() {
    return withToken(
            multipart("/api/jobs/{id}/files", jobId)
                .file(new MockMultipartFile("file", "a.png", "image/png", ImageBytes.PNG)))
        .session(poster);
  }

  private MockMultipartHttpServletRequestBuilder jpegUploadRequest() throws IOException {
    return withToken(
            multipart("/api/jobs/{id}/files", jobId)
                .file(
                    new MockMultipartFile(
                        "file", "a.jpg", "image/jpeg", TestImages.jpeg(1200, 800))))
        .session(poster);
  }

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder deleteRequest(
      long fileId) {
    return withToken(delete("/api/jobs/{id}/files/{fileId}", jobId, fileId)).session(poster);
  }

  private int filesOf() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_post_file WHERE job_post_id = ?", Integer.class, jobId);
  }

  private long diskFiles() throws IOException {
    try (Stream<Path> paths = Files.list(UPLOAD_DIR)) {
      return paths.count();
    }
  }

  private MockHttpSession login() throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
