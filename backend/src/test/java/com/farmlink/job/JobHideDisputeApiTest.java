package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class JobHideDisputeApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final String HIDE_BODY = "{\"reason\":\"사기 공고로 확인했습니다.\"}";
  private static final String COMMENT_BODY = "{\"comment\":\"출근 기록을 확인했습니다.\"}";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private long posterId;
  private int workerSeq;
  private MockHttpSession admin;
  private MockHttpSession other;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "hd-poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "hd-admin@farm.com", "ADMIN", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "hd-other@farm.com", "USER", "ACTIVE");
    admin = login("hd-admin@farm.com");
    other = login("hd-other@farm.com");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'hd-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[JOB-04] (E-21) DISPUTED 근무와 이의 가능 근무가 있는 ACCEPTED 지원이 있어도 공고를 내리면 200 HIDDEN이고 검색과 다른 회원의 상세에서 바로 빠진다. 두 지원과 근무는 그대로이고 다른 지원만 취소되며 JOB_CANCELED는 그 작업자에게만 간다")
  void hidesJobWithDisputes() throws Exception {
    long jobId = job(List.of(TODAY, TODAY.plusDays(1)));
    long disputedWorker = worker();
    long disputed = accepted(jobId, disputedWorker);
    WorkScheduleFixture.disputed(jdbc, disputed, disputedWorker, posterId, TODAY);
    WorkScheduleFixture.pending(jdbc, disputed, disputedWorker, TODAY.plusDays(1));
    long disputableWorker = worker();
    long disputable = accepted(jobId, disputableWorker);
    WorkScheduleFixture.reportedNoShow(jdbc, disputable, disputableWorker, TODAY, "SELF");
    WorkScheduleFixture.pending(jdbc, disputable, disputableWorker, TODAY.plusDays(1));
    long plainWorker = worker();
    long plain = accepted(jobId, plainWorker);
    WorkScheduleFixture.pending(jdbc, plain, plainWorker, TODAY);
    WorkScheduleFixture.pending(jdbc, plain, plainWorker, TODAY.plusDays(1));
    JobFixture.setAcceptedCount(jdbc, jobId, 3);
    doReturn(NOW.minus(Duration.ofDays(1))).when(clock).instant();
    mockMvc
        .perform(get("/api/jobs").session(other))
        .andExpect(jsonPath("$.content[*].id").value(hasItem((int) jobId)));
    doReturn(NOW).when(clock).instant();
    mockMvc.perform(get("/api/jobs/{id}", jobId).session(other)).andExpect(status().isOk());

    hide(jobId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("HIDDEN"));

    doReturn(NOW.minus(Duration.ofDays(1))).when(clock).instant();
    mockMvc
        .perform(get("/api/jobs").session(other))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(not(hasItem((int) jobId))));
    doReturn(NOW).when(clock).instant();
    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(other))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    assertThat(statusOf(disputed)).isEqualTo("ACCEPTED");
    assertThat(statusOf(disputable)).isEqualTo("ACCEPTED");
    assertThat(statusOf(plain)).isEqualTo("CANCELED");
    assertThat(attendances(disputed)).containsExactly("DISPUTED", "PENDING");
    assertThat(attendances(disputable)).containsExactly("NO_SHOW", "PENDING");
    assertThat(
            jdbc.queryForList(
                "SELECT member_id FROM notification WHERE type = 'JOB_CANCELED'", Long.class))
        .containsExactly(plainWorker);
  }

  @Test
  @DisplayName(
      "[JOB-04] (E-16) 오늘 코드 없이 출근을 신고한 근무가 있는 ACCEPTED 지원은 공고를 내려도 근무와 함께 그대로 남고, 작업자는 JOB_CANCELED 대신 JOB_HIDDEN_TO_WORKER를 받는다")
  void hideKeepsUncheckedReport() throws Exception {
    long jobId = job(List.of(TODAY, TODAY.plusDays(1)));
    long workerId = worker();
    long applicationId = accepted(jobId, workerId);
    WorkScheduleFixture.reportedPending(jdbc, applicationId, workerId, TODAY, "SELF");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, TODAY.plusDays(1));
    JobFixture.setAcceptedCount(jdbc, jobId, 1);

    hide(jobId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("HIDDEN"));

    assertThat(statusOf(applicationId)).isEqualTo("ACCEPTED");
    assertThat(attendances(applicationId)).containsExactly("PENDING", "PENDING");
    assertThat(
            jdbc.queryForList(
                "SELECT type FROM notification WHERE member_id = ?", String.class, workerId))
        .containsExactly("JOB_HIDDEN_TO_WORKER");
  }

  @Test
  @DisplayName(
      "[JOB-04] (E-21) 이의가 걸려 남은 지원의 작업자마다 JOB_HIDDEN_TO_WORKER 한 건이 공고 제목과 남은 근무일 안내를 담아 생기고, 취소된 지원의 작업자는 받지 않는다")
  void keptWorkersAreNotified() throws Exception {
    long jobId = job(List.of(TODAY, TODAY.plusDays(1)));
    long disputedWorker = worker();
    long disputed = accepted(jobId, disputedWorker);
    WorkScheduleFixture.disputed(jdbc, disputed, disputedWorker, posterId, TODAY);
    WorkScheduleFixture.pending(jdbc, disputed, disputedWorker, TODAY.plusDays(1));
    long disputableWorker = worker();
    long disputable = accepted(jobId, disputableWorker);
    WorkScheduleFixture.reportedNoShow(jdbc, disputable, disputableWorker, TODAY, "SELF");
    long plainWorker = worker();
    long plain = accepted(jobId, plainWorker);
    WorkScheduleFixture.pending(jdbc, plain, plainWorker, TODAY.plusDays(1));
    JobFixture.setAcceptedCount(jdbc, jobId, 3);
    String title =
        jdbc.queryForObject("SELECT title FROM job_post WHERE id = ?", String.class, jobId);

    hide(jobId).andExpect(status().isOk());

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT member_id, message, job_post_id FROM notification"
                + " WHERE type = 'JOB_HIDDEN_TO_WORKER' ORDER BY member_id");
    assertThat(rows)
        .extracting(row -> ((Number) row.get("member_id")).longValue())
        .containsExactly(disputedWorker, disputableWorker);
    assertThat(rows)
        .allSatisfy(row -> {
          assertThat(row.get("message"))
              .isEqualTo(
                  "\"%s\" 공고를 관리자가 내렸습니다. 끝나지 않은 지원과 남은 근무일은 그대로이니 일하러 가기 전에 구인자에게 확인하세요."
                      .formatted(title));
          assertThat(((Number) row.get("job_post_id")).longValue()).isEqualTo(jobId);
        });
    assertThat(
            jdbc.queryForList(
                "SELECT member_id FROM notification WHERE type = 'JOB_CANCELED'", Long.class))
        .containsExactly(plainWorker);
  }

  @Test
  @DisplayName(
      "[JOB-04] (E-21) 내린 공고에 남은 지원의 이의를 관리자가 인정하면 지원이 COMPLETED가 되고 정산이 생긴다. 이의 가능 근무는 내린 뒤에도 작업자가 이의를 내고, 관리자가 기각하면 지원이 NO_SHOW로 끝난다")
  void disputesFinishAfterHide() throws Exception {
    long jobId = job(List.of(TODAY));
    long disputedWorker = worker();
    long disputed = accepted(jobId, disputedWorker);
    WorkScheduleFixture.disputed(jdbc, disputed, disputedWorker, posterId, TODAY);
    long disputableWorker = worker();
    long disputable = accepted(jobId, disputableWorker);
    WorkScheduleFixture.reportedNoShow(jdbc, disputable, disputableWorker, TODAY, "SELF");
    JobFixture.setAcceptedCount(jdbc, jobId, 2);
    hide(jobId).andExpect(status().isOk());

    resolve(disputeIdOf(disputed), "accept").andExpect(status().isOk());
    mockMvc
        .perform(
            withToken(
                    post(
                        "/api/schedules/{id}/dispute",
                        WorkScheduleFixture.idOf(jdbc, disputable, TODAY)))
                .session(login(emailOf(disputableWorker)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"현장에서 출근을 신고했습니다.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.attendance").value("DISPUTED"));
    resolve(disputeIdOf(disputable), "dismiss").andExpect(status().isOk());

    assertThat(statusOf(disputed)).isEqualTo("COMPLETED");
    assertThat(
            jdbc.queryForObject(
                "SELECT work_days FROM settlement WHERE application_id = ?",
                Integer.class,
                disputed))
        .isEqualTo(1);
    assertThat(statusOf(disputable)).isEqualTo("NO_SHOW");
  }

  @Test
  @DisplayName(
      "[JOB-04] (E-01) 내린 공고에 이의 가능 근무로 남은 지원은 이의 기한이 지나면 자동 출근 대상 조회에 들어가고, 자동 출근이 NO_SHOW를 확정하고 COMPLETED로 끝내며 정산을 만든다")
  void autoAttendFinishesKeptApplication() throws Exception {
    long jobId = job(List.of(TODAY.minusDays(1), TODAY));
    long workerId = worker();
    long applicationId = accepted(jobId, workerId);
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, TODAY.minusDays(1), "POSTER");
    WorkScheduleFixture.reportedNoShow(jdbc, applicationId, workerId, TODAY, "SELF");
    JobFixture.setAcceptedCount(jdbc, jobId, 1);
    hide(jobId).andExpect(status().isOk());

    List<Long> targets = applicationService.findAutoAttendTargets(TODAY.plusDays(3));
    assertThat(targets).contains(applicationId);
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            s -> applicationService.autoAttend(List.of(applicationId), TODAY.plusDays(3)));

    assertThat(statusOf(applicationId)).isEqualTo("COMPLETED");
    assertThat(attendances(applicationId)).containsExactly("ATTENDED", "NO_SHOW");
    assertThat(
            jdbc.queryForObject(
                "SELECT work_days FROM settlement WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[MEM-05] 내린 공고에 이의가 걸린 ACCEPTED 지원이 남아 있으면 구인자의 탈퇴 요청은 409 WITHDRAW_BLOCKED이고 회원은 ACTIVE다")
  void posterWithKeptApplicationCannotWithdraw() throws Exception {
    long jobId = job(List.of(TODAY));
    long workerId = worker();
    long applicationId = accepted(jobId, workerId);
    WorkScheduleFixture.disputed(jdbc, applicationId, workerId, posterId, TODAY);
    JobFixture.setAcceptedCount(jdbc, jobId, 1);
    hide(jobId).andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(delete("/api/members/me"))
                .session(login("hd-poster@farm.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"%s\"}".formatted(PASSWORD)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("WITHDRAW_BLOCKED"));

    assertThat(
            jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, posterId))
        .isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName(
      "[MEM-05] 내린 공고에 이의로 남은 ACCEPTED 지원 2건이 있으면 구인자의 관리자 상세는 openPostCount 0, closedPostCount 0, acceptedAsPosterCount 2다")
  void adminDetailShowsKeptApplications() throws Exception {
    long jobId = job(List.of(TODAY));
    for (int i = 0; i < 2; i++) {
      long workerId = worker();
      long applicationId = accepted(jobId, workerId);
      WorkScheduleFixture.disputed(jdbc, applicationId, workerId, posterId, TODAY);
    }
    JobFixture.setAcceptedCount(jdbc, jobId, 2);
    hide(jobId).andExpect(status().isOk());

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/{id}", posterId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.openPostCount").value(0))
        .andExpect(jsonPath("$.activity.closedPostCount").value(0))
        .andExpect(jsonPath("$.activity.acceptedAsPosterCount").value(2));
  }

  private long job(List<LocalDate> workDates) {
    return JobFixture.insert(jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), workDates);
  }

  private long worker() {
    workerSeq++;
    return MemberFixture.insert(
        jdbc, encoder, "hd-worker" + workerSeq + "@farm.com", "USER", "ACTIVE");
  }

  private String emailOf(long memberId) {
    return jdbc.queryForObject("SELECT email FROM member WHERE id = ?", String.class, memberId);
  }

  private long accepted(long jobId, long workerId) {
    return ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
  }

  private long disputeIdOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT id FROM attendance_dispute WHERE application_id = ?", Long.class, applicationId);
  }

  private String statusOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private List<String> attendances(long applicationId) {
    return jdbc.queryForList(
        "SELECT attendance FROM work_schedule WHERE application_id = ? ORDER BY work_date",
        String.class,
        applicationId);
  }

  private ResultActions hide(long jobId) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/jobs/{id}/hide", jobId))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(HIDE_BODY));
  }

  private ResultActions resolve(long disputeId, String action) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/attendance-disputes/{id}/" + action, disputeId))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(COMMENT_BODY));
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
