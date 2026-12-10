package com.farmlink.review;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ReviewableApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private LocalDate today;
  private MockHttpSession worker;
  private MockHttpSession poster;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    worker = login("worker@farm.com");
    poster = login("poster@farm.com");
  }

  @Test
  @DisplayName(
      "[REV-01] 기한 안의 COMPLETED 지원은 작성 전 reviewable true·myReviewWritten false, 작성 후 reviewable false·myReviewWritten true다")
  void flipsAfterWriting() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(1));

    assertFlags(applicationId, worker, true, false);

    mockMvc
        .perform(
            withToken(post("/api/applications/{id}/reviews", applicationId))
                .session(worker)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":5}"))
        .andExpect(status().isCreated());

    assertFlags(applicationId, worker, false, true);
    assertFlags(applicationId, poster, true, false);
  }

  @Test
  @DisplayName("[REV-01] (E-07) NO_SHOW 지원은 구인자에게만 reviewable true이고 작업자에게는 false다")
  void noShowOnlyForPoster() throws Exception {
    long applicationId = finished("NO_SHOW", today.minusDays(1));

    assertFlags(applicationId, poster, true, false);
    assertFlags(applicationId, worker, false, false);
  }

  @Test
  @DisplayName("[REV-01] (E-07) 기한이 하루 지난 COMPLETED 지원은 reviewable false이고, 마지막 날은 true다")
  void windowBoundary() throws Exception {
    long lastDay = finished("COMPLETED", today.minusDays(14));
    long closed = finished("COMPLETED", today.minusDays(15));

    assertFlags(lastDay, worker, true, false);
    assertFlags(closed, worker, false, false);
  }

  @Test
  @DisplayName("[REV-01] ACCEPTED 지원은 reviewable false다")
  void acceptedIsNotReviewable() throws Exception {
    long jobId = jobId();
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");

    assertFlags(applicationId, worker, false, false);
  }

  @Test
  @DisplayName("[REV-01] 내 지원 목록과 공고별 지원자 목록의 항목도 reviewable·myReviewWritten을 채운다")
  void listsCarryFlags() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(1));

    mockMvc
        .perform(get("/api/applications/mine").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(applicationId))
        .andExpect(jsonPath("$.content[0].reviewable").value(true))
        .andExpect(jsonPath("$.content[0].myReviewWritten").value(false));
    mockMvc
        .perform(get("/api/jobs/{id}/applications", jobIdOf(applicationId)).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].reviewable").value(true))
        .andExpect(jsonPath("$.content[0].myReviewWritten").value(false));
  }

  private void assertFlags(
      long applicationId, MockHttpSession session, boolean reviewable, boolean written)
      throws Exception {
    mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.reviewable").value(reviewable))
        .andExpect(jsonPath("$.myReviewWritten").value(written));
  }

  private long jobIdOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT job_post_id FROM job_application WHERE id = ?", Long.class, applicationId);
  }

  private long jobId() {
    return JobFixture.insert(
        jdbc, posterId, "OPEN", LocalDateTime.of(2031, 1, 1, 9, 0), List.of(today.minusDays(20)));
  }

  private long finished(String status, LocalDate finishedDate) {
    return ApplicationFixture.insertFinished(
        jdbc, jobId(), workerId, status, finishedDate.atTime(18, 0));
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
