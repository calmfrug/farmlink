package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
import com.farmlink.support.ImageBytes;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.TestImages;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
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

class JobFileCommitTest extends SpyBeansIntegrationTestBase {

  private static final String EMAIL = "commit-poster@farm.com";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
  private long jobId;
  private MockHttpSession poster;

  @BeforeEach
  void setUp() throws Exception {
    emptyUploadDir();
    long posterId = MemberFixture.insert(jdbc, encoder, EMAIL, "USER", "ACTIVE");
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

    mockMvc
        .perform(
            withToken(
                    multipart("/api/jobs/{id}/files", jobId)
                        .file(
                            new MockMultipartFile(
                                "file", "a.jpg", "image/jpeg", TestImages.jpeg(1200, 800))))
                .session(poster))
        .andExpect(status().isInternalServerError());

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
