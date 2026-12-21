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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicationCancelApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String REASON_LENGTH = "사유는 2~500자로 입력하세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private LocalDate today;
  private MockHttpSession worker;
  private MockHttpSession poster;
  private MockHttpSession stranger;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "stranger@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    worker = login("worker@farm.com");
    poster = login("poster@farm.com");
    stranger = login("stranger@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName(
      "[APP-01] APPLIED 지원을 작업자가 취소하면 200 CANCELED이고 canceledBy APPLICANT, canceledAt이 기록된다")
  void workerCancels() throws Exception {
    long applicationId = applied();

    cancel(applicationId, worker, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"))
        .andExpect(jsonPath("$.canceledBy").value("APPLICANT"))
        .andExpect(jsonPath("$.canceledAt").isNotEmpty())
        .andExpect(jsonPath("$.poster.id").value(posterId))
        .andExpect(jsonPath("$.applicant").doesNotExist());

    assertThat(
            jdbc.queryForObject(
                "SELECT canceled_at FROM job_application WHERE id = ?",
                LocalDateTime.class,
                applicationId))
        .isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0, 0));
  }

  @Test
  @DisplayName(
      "[APP-01] APPLIED 지원을 구인자가 reason과 함께 취소하면 CANCELED이고 canceledBy POSTER, cancelReason이 저장된다")
  void posterCancels() throws Exception {
    long applicationId = applied();

    cancel(applicationId, poster, "{\"reason\":\"일정이 바뀌었습니다.\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"))
        .andExpect(jsonPath("$.canceledBy").value("POSTER"))
        .andExpect(jsonPath("$.cancelReason").value("일정이 바뀌었습니다."))
        .andExpect(jsonPath("$.applicant.id").value(workerId))
        .andExpect(jsonPath("$.poster").doesNotExist());

    assertThat(
            jdbc.queryForObject(
                "SELECT cancel_reason FROM job_application WHERE id = ?",
                String.class,
                applicationId))
        .isEqualTo("일정이 바뀌었습니다.");
  }

  @Test
  @DisplayName("[APP-01] (E-06) 작업자가 취소한 지원이 있는 공고에 다시 지원하면 201 APPLIED다")
  void reapplyAfterWorkerCancel() throws Exception {
    long applicationId = applied();
    cancel(applicationId, worker, null).andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/applications", jobIdOf(applicationId)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(ApplicationFixture.applyBody(jdbc, jobIdOf(applicationId)))
                .session(worker))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("APPLIED"));
  }

  @Test
  @DisplayName("[APP-01] (E-06) 구인자가 취소한(canceled_by=POSTER) 지원이 있는 공고에 다시 지원하면 201 APPLIED다")
  void reapplyAfterPosterCancel() throws Exception {
    long applicationId = applied();
    cancel(applicationId, poster, "{\"reason\":\"일정이 바뀌었습니다.\"}").andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/applications", jobIdOf(applicationId)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(ApplicationFixture.applyBody(jdbc, jobIdOf(applicationId)))
                .session(worker))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("APPLIED"));
  }

  @Test
  @DisplayName("[APP-01] 당사자가 아닌 USER가 조회 가능한 공고의 지원을 취소하면 403 FORBIDDEN이고 지원은 그대로다")
  void strangerCancelIsForbidden() throws Exception {
    long applicationId = applied();

    cancel(applicationId, stranger, null)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-01] 당사자가 아닌 USER가 지원을 단건 조회하면 403 FORBIDDEN이다")
  void strangerGetIsForbidden() throws Exception {
    long applicationId = applied();

    mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(stranger))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[APP-01] 당사자가 아닌 USER가 조회할 수 없는 공고의 지원을 조회하면 404 NOT_FOUND다 (D12)")
  void strangerGetOfHiddenJobIsNotFound() throws Exception {
    long jobId = job("HIDDEN");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(stranger))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[APP-01] 없는 지원을 조회하거나 취소하면 404 NOT_FOUND다")
  void unknownApplicationIsNotFound() throws Exception {
    mockMvc
        .perform(get("/api/applications/{id}", 999_999L).session(worker))
        .andExpect(status().isNotFound());
    cancel(999_999L, worker, null).andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("[APP-01] reason이 1자면 400 INVALID_INPUT이고 field는 reason이며 지원은 그대로다")
  void oneCharReasonIsInvalid() throws Exception {
    long applicationId = applied();

    cancel(applicationId, worker, "{\"reason\":\"가\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(REASON_LENGTH));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-01] reason이 공백뿐이면 400 INVALID_INPUT(필수 문구)이다")
  void blankReasonIsInvalid() throws Exception {
    long applicationId = applied();

    cancel(applicationId, worker, "{\"reason\":\"      \"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(REQUIRED));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "\\u3000", "\\u3000\\u3000"})
  @DisplayName("[APP-01] reason이 빈 문자열이거나 공백뿐이면 필수 문구 하나만 400으로 오고 지원은 그대로다")
  void blankReasonHasSingleRequiredMessage(String reason) throws Exception {
    long applicationId = applied();

    cancel(applicationId, worker, "{\"reason\":\"%s\"}".formatted(reason))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(REQUIRED));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-01] 작업자가 단건 조회하면 poster가 채워지고 applicant는 null이다")
  void workerGet() throws Exception {
    long applicationId = applied();

    mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(applicationId))
        .andExpect(jsonPath("$.job.title").value("사과 수확 일손"))
        .andExpect(jsonPath("$.poster.id").value(posterId))
        .andExpect(jsonPath("$.poster.name").value("김농부"))
        .andExpect(jsonPath("$.applicant").doesNotExist());
  }

  @Test
  @DisplayName("[APP-01] 구인자가 단건 조회하면 applicant가 채워지고 poster는 null이다")
  void posterGet() throws Exception {
    long applicationId = applied();

    mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicant.id").value(workerId))
        .andExpect(jsonPath("$.applicant.name").value("김농부"))
        .andExpect(jsonPath("$.applicant.gradeCode").value("SPROUT"))
        .andExpect(jsonPath("$.poster").doesNotExist());
  }

  @Test
  @DisplayName("[APP-01] 작성자가 SUSPENDED여도 작업자 본인은 지원을 200으로 조회한다")
  void workerGetsWhenPosterSuspended() throws Exception {
    long applicationId = applied();
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("APPLIED"));
  }

  @Test
  @DisplayName("[APP-01] 내 지원을 조회하면 지원 시각 내림차순이고 다른 작업자의 지원은 없다")
  void mineIsNewestFirstAndOwnOnly() throws Exception {
    long other = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    long job1 = job("OPEN");
    long job2 = job("OPEN");
    long job3 = job("OPEN");
    long oldest = ApplicationFixture.insert(jdbc, job1, workerId, "APPLIED", at(9));
    long newest = ApplicationFixture.insert(jdbc, job2, workerId, "CANCELED", at(11));
    long middle = ApplicationFixture.insert(jdbc, job3, workerId, "APPLIED", at(10));
    ApplicationFixture.insert(jdbc, job1, other, "APPLIED", at(12));

    mockMvc
        .perform(get("/api/applications/mine").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.content.length()").value(3))
        .andExpect(jsonPath("$.content[0].id").value(newest))
        .andExpect(jsonPath("$.content[1].id").value(middle))
        .andExpect(jsonPath("$.content[2].id").value(oldest))
        .andExpect(jsonPath("$.content[0].poster.id").value(posterId))
        .andExpect(jsonPath("$.content[0].applicant").doesNotExist());
  }

  @Test
  @DisplayName("[APP-01] APPLIED·CANCELED 지원이 있을 때 status=APPLIED로 내 지원을 조회하면 APPLIED만 온다")
  void mineFiltersByStatus() throws Exception {
    long applied = ApplicationFixture.insert(jdbc, job("OPEN"), workerId, "APPLIED", at(9));
    ApplicationFixture.insert(jdbc, job("OPEN"), workerId, "CANCELED", at(10));

    mockMvc
        .perform(get("/api/applications/mine").param("status", "APPLIED").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(applied))
        .andExpect(jsonPath("$.content[0].status").value("APPLIED"));
  }

  @Test
  @DisplayName("[APP-01] 첫 쪽이 가득 차면 내 지원 건수는 신청자와 status 조건을 함께 적용한 수다")
  void mineCountAppliesWorkerAndStatus() throws Exception {
    long other = MemberFixture.insert(jdbc, encoder, "other-worker@farm.com", "USER", "ACTIVE");
    ApplicationFixture.insert(jdbc, job("OPEN"), workerId, "APPLIED", at(9));
    ApplicationFixture.insert(jdbc, job("OPEN"), workerId, "APPLIED", at(10));
    ApplicationFixture.insert(jdbc, job("OPEN"), workerId, "CANCELED", at(11));
    ApplicationFixture.insert(jdbc, job("OPEN"), other, "APPLIED", at(12));

    mockMvc
        .perform(
            get("/api/applications/mine")
                .param("status", "APPLIED")
                .param("size", "1")
                .session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[APP-01] 첫 쪽이 가득 차면 공고 지원자 건수는 공고와 status 조건을 함께 적용한 수다")
  void byJobCountAppliesJobAndStatus() throws Exception {
    long second = MemberFixture.insert(jdbc, encoder, "count-w2@farm.com", "USER", "ACTIVE");
    long third = MemberFixture.insert(jdbc, encoder, "count-w3@farm.com", "USER", "ACTIVE");
    long jobId = job("OPEN");
    long otherJobId = job("OPEN");
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", at(9));
    ApplicationFixture.insert(jdbc, jobId, second, "APPLIED", at(10));
    ApplicationFixture.insert(jdbc, jobId, third, "CANCELED", at(11));
    ApplicationFixture.insert(jdbc, otherJobId, workerId, "APPLIED", at(12));

    mockMvc
        .perform(
            get("/api/jobs/{id}/applications", jobId)
                .param("status", "APPLIED")
                .param("size", "1")
                .session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[APP-01] 지원자 3명인 공고의 지원자 목록은 지원 시각 오름차순이고 applicant가 채워진다")
  void byJobIsOldestFirst() throws Exception {
    long second = MemberFixture.insert(jdbc, encoder, "w2@farm.com", "USER", "ACTIVE");
    long third = MemberFixture.insert(jdbc, encoder, "w3@farm.com", "USER", "ACTIVE");
    long jobId = job("OPEN");
    ApplicationFixture.insert(jdbc, jobId, third, "APPLIED", at(11));
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", at(9));
    ApplicationFixture.insert(jdbc, jobId, second, "APPLIED", at(10));

    mockMvc
        .perform(get("/api/jobs/{id}/applications", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.content[0].applicant.id").value(workerId))
        .andExpect(jsonPath("$.content[1].applicant.id").value(second))
        .andExpect(jsonPath("$.content[2].applicant.id").value(third))
        .andExpect(jsonPath("$.content[0].applicant.name").value("김농부"))
        .andExpect(jsonPath("$.content[0].applicant.gradeCode").value("SPROUT"))
        .andExpect(jsonPath("$.content[0].poster").doesNotExist());
  }

  @Test
  @DisplayName("[APP-01] 다른 회원의 OPEN 공고의 지원자 목록을 조회하면 403 FORBIDDEN이다")
  void byJobOfOthersOpenIsForbidden() throws Exception {
    long jobId = job("OPEN");

    mockMvc
        .perform(get("/api/jobs/{id}/applications", jobId).session(stranger))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[APP-01] 다른 회원의 HIDDEN 공고의 지원자 목록을 조회하면 404 NOT_FOUND다 (D12)")
  void byJobOfOthersPendingIsNotFound() throws Exception {
    long jobId = job("HIDDEN");

    mockMvc
        .perform(get("/api/jobs/{id}/applications", jobId).session(stranger))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[APP-01] ADMIN이 지원 관련 네 엔드포인트를 호출하면 모두 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    long jobId = job("OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    mockMvc
        .perform(get("/api/jobs/{id}/applications", jobId).session(admin))
        .andExpect(status().isForbidden());
    mockMvc.perform(get("/api/applications/mine").session(admin)).andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(admin))
        .andExpect(status().isForbidden());
    cancel(applicationId, admin, null).andExpect(status().isForbidden());

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  private LocalDateTime at(int hour) {
    return LocalDateTime.of(2031, 3, 20, hour, 0);
  }

  private long job(String status) {
    return JobFixture.insert(
        jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(today.plusDays(3)));
  }

  private long applied() {
    return ApplicationFixture.insert(jdbc, job("OPEN"), workerId, "APPLIED");
  }

  private long jobIdOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT job_post_id FROM job_application WHERE id = ?", Long.class, applicationId);
  }

  private String statusOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private ResultActions cancel(long applicationId, MockHttpSession session, String body)
      throws Exception {
    var request = withToken(post("/api/applications/{id}/cancel", applicationId)).session(session);
    if (body != null) {
      request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
    return mockMvc.perform(request);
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
