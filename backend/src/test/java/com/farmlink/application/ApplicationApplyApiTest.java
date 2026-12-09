package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicationApplyApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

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
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    worker = login("worker@farm.com");
    poster = login("poster@farm.com");
  }

  @Test
  @DisplayName("[APP-01] OPEN 공고에 다른 USER가 지원하면 201 APPLIED이고 applied_at이 기록된다")
  void applies() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    apply(jobId, worker)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("APPLIED"))
        .andExpect(jsonPath("$.job.id").value(jobId))
        .andExpect(jsonPath("$.job.title").value("사과 수확 일손"))
        .andExpect(jsonPath("$.job.status").value("OPEN"))
        .andExpect(jsonPath("$.job.firstWorkDate").value(today.plusDays(2).toString()))
        .andExpect(jsonPath("$.job.lastWorkDate").value(today.plusDays(2).toString()))
        .andExpect(jsonPath("$.job.dailyWage").value(120000))
        .andExpect(jsonPath("$.poster.id").value(posterId))
        .andExpect(jsonPath("$.poster.name").isNotEmpty())
        .andExpect(jsonPath("$.applicant").doesNotExist())
        .andExpect(jsonPath("$.reviewable").value(false))
        .andExpect(jsonPath("$.myReviewWritten").value(false));

    assertThat(
            jdbc.queryForObject(
                "SELECT applied_at FROM job_application WHERE job_post_id = ? AND applicant_id = ?",
                LocalDateTime.class,
                jobId,
                workerId))
        .isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[APP-01] PENDING 공고에 지원하면 404 NOT_FOUND다 (검사 1)")
  void pendingJobIsNotFound() throws Exception {
    long jobId = job("PENDING", today.plusDays(2));

    apply(jobId, worker)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 작성자가 SUSPENDED인 OPEN 공고에 지원하면 404 NOT_FOUND다 (검사 1)")
  void suspendedPosterJobIsNotFound() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    apply(jobId, worker)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 없는 공고에 지원하면 404 NOT_FOUND다")
  void unknownJobIsNotFound() throws Exception {
    apply(999_999L, worker)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[APP-01] 본인 OPEN 공고에 지원하면 409 INVALID_STATE다 (검사 3)")
  void ownJobIsInvalidState() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    apply(jobId, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] CLOSED 공고에 지원하면 409 INVALID_STATE다 (검사 4)")
  void closedJobIsInvalidState() throws Exception {
    long jobId = job("CLOSED", today.plusDays(2));

    apply(jobId, worker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 첫 작업일이 오늘인 OPEN 공고에 지원하면 409 INVALID_STATE다 (검사 5, 경계값)")
  void firstWorkDateTodayIsInvalidState() throws Exception {
    long jobId = job("OPEN", today);

    apply(jobId, worker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 첫 작업일이 내일인 OPEN 공고에 지원하면 201이다 (경계값)")
  void firstWorkDateTomorrowIsCreated() throws Exception {
    long jobId = job("OPEN", today.plusDays(1));

    apply(jobId, worker).andExpect(status().isCreated());

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[APP-01] 같은 공고에 APPLIED 지원이 있는 작업자가 다시 지원하면 409 DUPLICATE다 (검사 7)")
  void duplicateApplication() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    apply(jobId, worker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"));

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[APP-01] (E-06) 같은 공고에 REJECTED 지원 행이 있는 작업자가 지원하면 409 INVALID_STATE다 (검사 8)")
  void rejectedApplicantCannotReapply() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    ApplicationFixture.insert(jdbc, jobId, workerId, "REJECTED");

    apply(jobId, worker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[APP-01] ADMIN으로 로그인해 지원하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    apply(jobId, login("admin@farm.com"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 비로그인으로 지원하면 401 UNAUTHORIZED다")
  void anonymousIsUnauthorized() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    mockMvc
        .perform(withToken(post("/api/jobs/{id}/applications", jobId)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 지원한 작업자가 공고 상세를 조회하면 myApplication이 {id, APPLIED}다")
  void detailShowsMyApplication() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.myApplication.id").value(applicationId))
        .andExpect(jsonPath("$.myApplication.status").value("APPLIED"));
  }

  @Test
  @DisplayName("[APP-01] APPLIED 지원이 있는 공고를 작성자가 상세 조회하면 hasActiveApplications가 true다")
  void detailShowsActiveApplications() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasActiveApplications").value(true));
  }

  @Test
  @DisplayName("[APP-01] 지원 이력이 있는 공고를 작성자가 내 공고로 조회하면 deletable이 false다")
  void mineIsNotDeletableWithApplication() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    ApplicationFixture.insert(jdbc, jobId, workerId, "CANCELED");

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(jobId))
        .andExpect(jsonPath("$.content[0].deletable").value(false));
  }

  @Test
  @DisplayName("[APP-01] 지원 이력이 있는 공고와 없는 공고가 섞인 내 공고를 조회하면 deletable이 각각 false와 true다")
  void mineDeletableMixedPage() throws Exception {
    long withApplication = job("OPEN", today.plusDays(2));
    long without = job("OPEN", today.plusDays(3));
    ApplicationFixture.insert(jdbc, withApplication, workerId, "APPLIED");

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[?(@.id==%d)].deletable".formatted(withApplication)).value(false))
        .andExpect(jsonPath("$.content[?(@.id==%d)].deletable".formatted(without)).value(true));
  }

  private long job(String status, LocalDate firstWorkDate) {
    return JobFixture.insert(
        jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(firstWorkDate));
  }

  private int countOf(long jobId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_application WHERE job_post_id = ?", Integer.class, jobId);
  }

  private ResultActions apply(long jobId, MockHttpSession session) throws Exception {
    return mockMvc.perform(withToken(post("/api/jobs/{id}/applications", jobId)).session(session));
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
