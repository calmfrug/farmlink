package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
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
class JobHideApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final String REASON = "부적절한 내용이 있습니다.";
  private static final String BODY = "{\"reason\":\"%s\"}".formatted(REASON);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long adminId;
  private long workerId;
  private long worker2Id;
  private long appliedWorkerId;
  private LocalDate today;
  private MockHttpSession admin;
  private MockHttpSession user;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    worker2Id = MemberFixture.insert(jdbc, encoder, "worker2@farm.com", "USER", "ACTIVE");
    appliedWorkerId = MemberFixture.insert(jdbc, encoder, "applied@farm.com", "USER", "ACTIVE");
    admin = login("admin@farm.com");
    user = login("poster@farm.com");
  }

  @Test
  @DisplayName(
      "[JOB-04] OPEN 공고를 관리자가 사유와 함께 내리면 200 HIDDEN이고 hiddenReason이 응답에 있으며 hidden_by는 관리자, hidden_at은 Clock 시각이다")
  void hidesOpenJob() throws Exception {
    long id = job("OPEN", today.plusDays(3));

    hide(id, admin, BODY)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.status").value("HIDDEN"))
        .andExpect(jsonPath("$.hiddenReason").value(REASON));

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT status, hidden_reason, hidden_by, hidden_at, updated_at FROM job_post"
                + " WHERE id = ?",
            id);
    assertThat(row)
        .containsEntry("status", "HIDDEN")
        .containsEntry("hidden_reason", REASON)
        .containsEntry("hidden_by", adminId)
        .containsEntry("hidden_at", NOW_KST)
        .containsEntry("updated_at", NOW_KST);
  }

  @Test
  @DisplayName("[JOB-04] 오늘 <= 마지막 작업일인 CLOSED 공고를 내리면 200 HIDDEN이다")
  void hidesClosedJob() throws Exception {
    long id = job("CLOSED", today.plusDays(3));

    hide(id, admin, BODY)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HIDDEN"));

    assertThat(statusOf(id)).isEqualTo("HIDDEN");
  }

  @ParameterizedTest
  @ValueSource(strings = {"COMPLETED", "CANCELED", "HIDDEN"})
  @DisplayName("[JOB-04] COMPLETED·CANCELED·HIDDEN 공고를 내리면 409 INVALID_STATE이고 상태가 그대로다")
  void rejectsNonHideableStatus(String current) throws Exception {
    long id = job(current, today.plusDays(3));

    hide(id, admin, BODY)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(statusOf(id)).isEqualTo(current);
  }

  @Test
  @DisplayName("[JOB-04] 오늘 > 마지막 작업일인 OPEN 공고를 내리면 409 INVALID_STATE이고 오늘 = 마지막 작업일이면 200이다")
  void checksLastWorkDate() throws Exception {
    long past = job("OPEN", today.minusDays(1));
    long onLastDay = job("OPEN", today);

    hide(past, admin, BODY)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    hide(onLastDay, admin, BODY).andExpect(status().isOk());

    assertThat(statusOf(past)).isEqualTo("OPEN");
    assertThat(statusOf(onLastDay)).isEqualTo("HIDDEN");
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "{\"reason\":\"   \"}"})
  @DisplayName("[JOB-04] reason이 없거나 공백만 있으면 400 INVALID_INPUT이고 field reason 항목 하나이며 공고는 그대로다")
  void requiresReason(String body) throws Exception {
    long id = job("OPEN", today.plusDays(3));

    hide(id, admin, body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("필수 항목입니다. 값을 입력하거나 고르세요."));

    assertThat(statusOf(id)).isEqualTo("OPEN");
    assertThat(
            jdbc.queryForObject(
                "SELECT hidden_reason FROM job_post WHERE id = ?", String.class, id))
        .isNull();
  }

  @Test
  @DisplayName("[JOB-04] 없는 공고 id를 내리면 404 NOT_FOUND다")
  void unknownJob() throws Exception {
    hide(999_999L, admin, BODY)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName(
      "[JOB-04] USER 로그인은 403 FORBIDDEN이고 공고는 그대로다. 비로그인은 401, CSRF 토큰이 없으면 403 CSRF_INVALID다")
  void rejectsNonAdminAndMissingToken() throws Exception {
    long id = job("OPEN", today.plusDays(3));

    hide(id, user, BODY)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    hide(id, null, BODY)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    mockMvc
        .perform(
            post("/api/admin/jobs/{id}/hide", id)
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

    assertThat(statusOf(id)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[JOB-04] (E-16) 같은 데이터의 공고를 내리면 취소했을 때와 지원·근무·정산 행이 같다. 지원의 cancel_reason은 내린 사유다")
  void cleansUpLikeCancel() throws Exception {
    long canceled = jobWithApplications(workerId);
    long hidden = jobWithApplications(worker2Id);

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/cancel", canceled))
                .session(user)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
        .andExpect(status().isOk());
    hide(hidden, admin, "{\"reason\":\"비가 와서 취소합니다.\"}").andExpect(status().isOk());

    assertThat(cleanupRows(hidden)).isEqualTo(cleanupRows(canceled));
    assertThat(cleanupRows(hidden).get("applications")).asList().isNotEmpty();
    assertThat(cleanupRows(hidden).get("settlements")).asList().hasSize(1);
  }

  @Test
  @DisplayName("[JOB-04] APPLIED·ACCEPTED 지원의 cancel_reason은 내린 사유이고 canceled_by는 POSTER다")
  void copiesHiddenReasonToApplications() throws Exception {
    long id = job("OPEN", today.plusDays(3));
    long applied = ApplicationFixture.insert(jdbc, id, workerId, "APPLIED");
    long accepted = ApplicationFixture.insert(jdbc, id, worker2Id, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, accepted, worker2Id, today.plusDays(3));
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", id);

    hide(id, admin, BODY).andExpect(status().isOk());

    for (long applicationId : List.of(applied, accepted)) {
      assertThat(
              jdbc.queryForMap(
                  "SELECT status, canceled_by, cancel_reason FROM job_application WHERE id = ?",
                  applicationId))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "POSTER")
          .containsEntry("cancel_reason", REASON);
    }
  }

  @Test
  @DisplayName(
      "[JOB-04] (E-26) OFFERED 제안이 있는 공고를 내리면 제안이 CANCELED(SYSTEM)가 되고 제안 받은 작업자에게 알림이 생기지 않는다")
  void cancelsOfferedOffersSilently() throws Exception {
    long id = job("OPEN", today.plusDays(3));
    long seekerPostId =
        SeekerPostFixture.insert(
            jdbc, workerId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(today.plusDays(3)));
    long offerId = JobOfferFixture.insert(jdbc, id, seekerPostId, posterId, workerId, "OFFERED");

    hide(id, admin, BODY).andExpect(status().isOk());

    assertThat(jdbc.queryForMap("SELECT status, canceled_by FROM job_offer WHERE id = ?", offerId))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id = ?", Integer.class, workerId))
        .isZero();
  }

  @Test
  @DisplayName("[JOB-04] 정지된 구인자의 OPEN 공고를 관리자가 내리면 200 HIDDEN이다")
  void hidesSuspendedPostersJob() throws Exception {
    long suspended = MemberFixture.insert(jdbc, encoder, "sus@farm.com", "USER", "SUSPENDED");
    long id =
        JobFixture.insert(
            jdbc,
            suspended,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(today.plusDays(3)));

    hide(id, admin, BODY)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HIDDEN"));

    assertThat(statusOf(id)).isEqualTo("HIDDEN");
  }

  private long jobWithApplications(long acceptedWorker) {
    long id =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(today.minusDays(1), today.plusDays(1)));
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", id);
    ApplicationFixture.insert(jdbc, id, appliedWorkerId, "APPLIED");
    long accepted = ApplicationFixture.insert(jdbc, id, acceptedWorker, "ACCEPTED");
    jdbc.update(
        "UPDATE job_application SET accepted_at = '2031-03-25 10:00:00', decided_at ="
            + " '2031-03-25 10:00:00' WHERE id = ?",
        accepted);
    WorkScheduleFixture.attended(jdbc, accepted, acceptedWorker, today.minusDays(1), "POSTER");
    WorkScheduleFixture.pending(jdbc, accepted, acceptedWorker, today.plusDays(1));
    return id;
  }

  private Map<String, Object> cleanupRows(long jobId) {
    return Map.of(
        "job",
        jdbc.queryForObject(
            "SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?",
            Integer.class,
            jobId),
        "applications",
        jdbc.queryForList(
            "SELECT status, canceled_by, cancel_reason, canceled_at FROM job_application"
                + " WHERE job_post_id = ? ORDER BY status, id",
            jobId),
        "schedules",
        jdbc.queryForList(
            "SELECT s.work_date, s.attendance, s.checked_by, s.checked_at FROM work_schedule s"
                + " JOIN job_application a ON a.id = s.application_id WHERE a.job_post_id = ?"
                + " ORDER BY s.work_date",
            jobId),
        "settlements",
        jdbc.queryForList(
            "SELECT s.work_days, s.amount, s.status FROM settlement s JOIN job_application a"
                + " ON a.id = s.application_id WHERE a.job_post_id = ?",
            jobId));
  }

  private long job(String status, LocalDate lastWorkDate) {
    return JobFixture.insert(
        jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(lastWorkDate));
  }

  private String statusOf(long id) {
    return jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, id);
  }

  private ResultActions hide(long id, MockHttpSession session, String body) throws Exception {
    var request =
        withToken(post("/api/admin/jobs/{id}/hide", id))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body);
    return mockMvc.perform(session == null ? request : request.session(session));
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
