package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.ImageBytes;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

class JobDeleteApiTest extends SpyBeansIntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private MockHttpSession poster;
  private MockHttpSession other;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    emptyUploadDir();
    posterId = MemberFixture.insert(jdbc, encoder, "del-poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "del-worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "del-other@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "del-admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("del-poster@farm.com");
    other = login("del-other@farm.com");
    admin = login("del-admin@farm.com");
  }

  @AfterEach
  void cleanUp() {
    emptyUploadDir();
    jdbc.update("DELETE FROM report");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_file");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'del-%@farm.com'");
  }

  @ParameterizedTest
  @ValueSource(strings = {"OPEN"})
  @DisplayName(
      "[JOB-01] (E-13) 지원 이력이 없는 공고를 작성자가 삭제하면 204이고 job_post·job_post_date·job_post_file 행이 없다")
  void deletesRows(String jobStatus) throws Exception {
    long id = job(jobStatus);
    JobFixture.insertFile(jdbc, id, UUID.randomUUID().toString());

    remove(id, poster).andExpect(status().isNoContent());

    assertThat(count("job_post", "id", id)).isZero();
    assertThat(count("job_post_date", "job_post_id", id)).isZero();
    assertThat(count("job_post_file", "job_post_id", id)).isZero();
  }

  @Test
  @DisplayName("[JOB-01] (E-13) 사진 2장이 있는 공고를 삭제하면 커밋 뒤 원본과 썸네일 4개가 지워진다")
  void removesDiskFilesAfterCommit() throws Exception {
    long id = job("OPEN");
    storedFile(id);
    storedFile(id);
    assertThat(diskFiles()).isEqualTo(4);

    remove(id, poster).andExpect(status().isNoContent());

    assertThat(diskFiles()).isZero();
  }

  @Test
  @DisplayName("[JOB-01] (E-13) CANCELED 지원만 있는 OPEN 공고를 삭제하면 409 INVALID_STATE이고 공고가 남는다")
  void canceledApplicationBlocksDelete() throws Exception {
    long id = job("OPEN");
    ApplicationFixture.insert(jdbc, id, workerId, "CANCELED");

    remove(id, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(count("job_post", "id", id)).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"RECEIVED", "ACCEPTED", "DISMISSED"})
  @DisplayName(
      "[JOB-01] (E-13) 신고가 가리키는 OPEN 공고를 처리 상태와 무관하게 삭제하면 409 INVALID_STATE이고 공고와 신고가 남으며 mine의 deletable은 false다")
  void reportedJobCannotBeDeleted(String reportStatus) throws Exception {
    long id = job("OPEN");
    long reportId =
        ReportFixture.insert(
            jdbc, workerId, posterId, "FAKE_POST", id, null, LocalDateTime.of(2031, 3, 2, 9, 0));
    jdbc.update("UPDATE report SET status = ? WHERE id = ?", reportStatus, reportId);

    remove(id, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(count("job_post", "id", id)).isEqualTo(1);
    assertThat(count("report", "id", reportId)).isEqualTo(1);
    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(id))
        .andExpect(jsonPath("$.content[0].deletable").value(false));
  }

  @Test
  @DisplayName("[JOB-01] (E-13) 다른 공고만 신고당했으면 신고가 없는 공고는 삭제할 수 있고 deletable은 true다")
  void unreportedJobIsDeletable() throws Exception {
    long reported = job("OPEN");
    long clean = job("OPEN");
    ReportFixture.insert(
        jdbc, workerId, posterId, "FAKE_POST", reported, null, LocalDateTime.of(2031, 3, 2, 9, 0));

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(jsonPath("$.content[?(@.id==" + clean + ")].deletable").value(true));
    remove(clean, poster).andExpect(status().isNoContent());

    assertThat(count("job_post", "id", clean)).isZero();
  }

  @Test
  @DisplayName("[JOB-01] 다른 회원의 OPEN 공고를 삭제하면 403 FORBIDDEN이고 공고가 남는다")
  void otherMemberOpenIsForbidden() throws Exception {
    long id = job("OPEN");

    remove(id, other)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(count("job_post", "id", id)).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-01] (D12) 다른 회원의 HIDDEN 공고를 삭제하면 404 NOT_FOUND이고 공고가 남는다")
  void otherMemberHiddenIsNotFound() throws Exception {
    long id = job("HIDDEN");

    remove(id, other)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(count("job_post", "id", id)).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-01] 없는 id를 삭제하면 404 NOT_FOUND다")
  void missingIsNotFound() throws Exception {
    remove(999_999L, poster)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-01] ADMIN이 삭제하면 403 FORBIDDEN이고 공고가 남는다")
  void adminIsForbidden() throws Exception {
    long id = job("OPEN");

    remove(id, admin)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(count("job_post", "id", id)).isEqualTo(1);
  }

  private ResultActions remove(long id, MockHttpSession session) throws Exception {
    return mockMvc.perform(withToken(delete("/api/jobs/{id}", id)).session(session));
  }

  private long job(String jobStatus) {
    return JobFixture.insert(
        jdbc,
        posterId,
        jobStatus,
        LocalDateTime.of(2031, 3, 1, 9, 0),
        List.of(LocalDate.now(clock).plusDays(10)));
  }

  private void storedFile(long jobId) throws IOException {
    String storedName = UUID.randomUUID().toString();
    Files.write(UPLOAD_DIR.resolve(storedName), ImageBytes.PNG);
    Files.write(UPLOAD_DIR.resolve(storedName + "-thumb"), ImageBytes.PNG);
    JobFixture.insertFile(jdbc, jobId, storedName);
  }

  private long diskFiles() throws IOException {
    try (Stream<Path> paths = Files.list(UPLOAD_DIR)) {
      return paths.count();
    }
  }

  private int count(String table, String column, long id) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, id);
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
