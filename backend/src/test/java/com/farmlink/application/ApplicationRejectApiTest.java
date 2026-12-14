package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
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
class ApplicationRejectApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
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
      "[APP-02] APPLIED 지원을 구인자가 reason과 함께 거절하면 200 REJECTED, decidedAt 기록, rejectReason 저장")
  void rejectsWithReason() throws Exception {
    long applicationId = applied();

    reject(applicationId, poster, "{\"reason\":\"이미 인원이 정해졌습니다.\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"))
        .andExpect(jsonPath("$.decidedAt").isNotEmpty())
        .andExpect(jsonPath("$.rejectReason").value("이미 인원이 정해졌습니다."))
        .andExpect(jsonPath("$.applicant.id").value(workerId));

    assertThat(
            jdbc.queryForObject(
                "SELECT decided_at FROM job_application WHERE id = ?",
                LocalDateTime.class,
                applicationId))
        .isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0, 0));
    assertThat(
            jdbc.queryForObject(
                "SELECT reject_reason FROM job_application WHERE id = ?",
                String.class,
                applicationId))
        .isEqualTo("이미 인원이 정해졌습니다.");
  }

  @Test
  @DisplayName("[APP-02] APPLIED 지원을 reason 없이 거절하면 200 REJECTED이고 rejectReason이 null이다")
  void rejectsWithoutReason() throws Exception {
    long applicationId = applied();

    reject(applicationId, poster, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"))
        .andExpect(jsonPath("$.rejectReason").doesNotExist());

    assertThat(statusOf(applicationId)).isEqualTo("REJECTED");
    assertThat(
            jdbc.queryForObject(
                "SELECT reject_reason FROM job_application WHERE id = ?",
                String.class,
                applicationId))
        .isNull();
  }

  @Test
  @DisplayName("[APP-02] (E-06) 거절된 작업자가 같은 공고에 다시 지원하면 409 INVALID_STATE다")
  void reapplyAfterRejectIsInvalidState() throws Exception {
    long applicationId = applied();
    reject(applicationId, poster, null).andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/applications", jobIdOf(applicationId)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(ApplicationFixture.applyBody(jdbc, jobIdOf(applicationId)))
                .session(worker))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
  }

  @Test
  @DisplayName("[APP-02] 다른 회원의 OPEN 공고에 온 지원을 거절하면 403 FORBIDDEN이고 지원은 그대로다")
  void strangerIsForbidden() throws Exception {
    long applicationId = applied();

    reject(applicationId, stranger, null)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-02] 작성자가 SUSPENDED라 조회할 수 없는 공고의 지원을 다른 회원이 거절하면 404 NOT_FOUND다 (D12)")
  void strangerOfHiddenJobIsNotFound() throws Exception {
    long applicationId = applied();
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    reject(applicationId, stranger, null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-02] 지원한 작업자 본인이 거절을 호출하면 403 FORBIDDEN이고 지원은 그대로다")
  void workerIsForbidden() throws Exception {
    long applicationId = applied();

    reject(applicationId, worker, null)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-02] reason이 501자면 400 INVALID_INPUT이고 field는 reason이며 지원은 그대로다")
  void tooLongReasonIsInvalid() throws Exception {
    long applicationId = applied();

    reject(applicationId, poster, "{\"reason\":\"%s\"}".formatted("가".repeat(501)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(REASON_LENGTH));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-02] ADMIN이 거절을 호출하면 403 FORBIDDEN이고 지원은 그대로다")
  void adminIsForbidden() throws Exception {
    long applicationId = applied();

    reject(applicationId, admin, null)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-02] 없는 지원 id를 거절하면 404 NOT_FOUND다")
  void unknownApplicationIsNotFound() throws Exception {
    reject(999_999L, poster, null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  private long applied() {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(today.plusDays(3)));
    return ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
  }

  private long jobIdOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT job_post_id FROM job_application WHERE id = ?", Long.class, applicationId);
  }

  private String statusOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private ResultActions reject(long applicationId, MockHttpSession session, String body)
      throws Exception {
    var request = withToken(post("/api/applications/{id}/reject", applicationId)).session(session);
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
