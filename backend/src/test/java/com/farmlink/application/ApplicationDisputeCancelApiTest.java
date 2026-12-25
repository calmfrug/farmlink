package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

class ApplicationDisputeCancelApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDate YESTERDAY = TODAY.minusDays(1);
  private static final String REASON = "{\"reason\":\"일정이 바뀌었습니다.\"}";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private int workerSeq;
  private MockHttpSession poster;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "dc-poster@farm.com", "USER", "ACTIVE");
    poster = login("dc-poster@farm.com");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'dc-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-21) 이의 가능 근무가 있는 ACCEPTED 지원을 구인자가 취소하면 409 INVALID_STATE이고 지원은 ACCEPTED다")
  void posterCannotCancelWithDisputableSchedule() throws Exception {
    long worker = worker();
    long applicationId = acceptedWithDisputable(worker);

    cancel(applicationId, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(statusOf(applicationId)).isEqualTo("ACCEPTED");
  }

  @Test
  @DisplayName("[APP-04] (E-21) 이의 가능 근무가 있는 지원을 작업자가 취소하면 200 CANCELED이고 E-16대로 정산이 생긴다")
  void workerMayCancelWithDisputableSchedule() throws Exception {
    long worker = worker();
    long applicationId = acceptedWithDisputable(worker);

    cancel(applicationId, login("dc-worker" + workerSeq + "@farm.com"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"));

    assertThat(
            jdbc.queryForObject(
                "SELECT work_days FROM settlement WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[APP-04] (E-16) 오늘 CODE로 신고한 근무는 구인자가 지원을 취소해도 ATTENDED(SYSTEM)로 남아 정산 일수에 든다")
  void todayCodeScheduleIsKeptAsAttended() throws Exception {
    long codeWorker = worker();
    long codeApplication = accepted(List.of(TODAY), codeWorker);
    WorkScheduleFixture.reportedPending(jdbc, codeApplication, codeWorker, TODAY, "CODE");

    cancel(codeApplication, poster).andExpect(status().isOk());

    assertThat(schedules(codeApplication))
        .singleElement()
        .satisfies(s ->
            assertThat(s)
                .containsEntry("attendance", "ATTENDED")
                .containsEntry("checked_by", "SYSTEM"));
    assertThat(
            jdbc.queryForObject(
                "SELECT work_days FROM settlement WHERE application_id = ?",
                Integer.class,
                codeApplication))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[APP-01] (E-16) 오늘 코드 없이 출근을 신고한 근무가 있으면 구인자의 취소는 409 ATTENDANCE_UNCHECKED이고 지원과 근무가 그대로다")
  void posterCannotCancelWithUncheckedReport() throws Exception {
    long worker = worker();
    long applicationId = acceptedWithUncheckedReport(worker);

    cancel(applicationId, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ATTENDANCE_UNCHECKED"));

    assertThat(statusOf(applicationId)).isEqualTo("ACCEPTED");
    assertThat(schedules(applicationId))
        .extracting(s -> s.get("attendance"))
        .containsExactly("PENDING", "PENDING");
  }

  @Test
  @DisplayName("[APP-01] (E-16) 신고한 오늘 근무를 출근으로 처리하면 구인자가 취소할 수 있고 그날이 정산에 든다")
  void posterMayCancelAfterCheckingReport() throws Exception {
    long worker = worker();
    long applicationId = acceptedWithUncheckedReport(worker);
    check(applicationId, TODAY, "ATTENDED").andExpect(status().isOk());

    cancel(applicationId, poster)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"));

    assertThat(workDaysOf(applicationId)).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[APP-01] (E-16, E-21) 신고한 오늘 근무를 노쇼로 처리하면 구인자의 취소는 409 INVALID_STATE이고 작업자가 이의를 낼 수 있다")
  void noShowAfterReportLeavesDispute() throws Exception {
    long worker = worker();
    long applicationId = acceptedWithUncheckedReport(worker);
    check(applicationId, TODAY, "NO_SHOW").andExpect(status().isOk());

    cancel(applicationId, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    mockMvc
        .perform(
            withToken(
                    post(
                        "/api/schedules/{id}/dispute",
                        WorkScheduleFixture.idOf(jdbc, applicationId, TODAY)))
                .session(login("dc-worker" + workerSeq + "@farm.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(REASON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.attendance").value("DISPUTED"));
  }

  @Test
  @DisplayName("[APP-01] (E-16) 오늘 코드 없이 출근을 신고한 작업자가 스스로 취소하면 200 CANCELED이고 오늘 이후 근무가 지워진다")
  void workerMayCancelOwnReport() throws Exception {
    long worker = worker();
    long applicationId = acceptedWithUncheckedReport(worker);

    cancel(applicationId, login("dc-worker" + workerSeq + "@farm.com"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"));

    assertThat(schedules(applicationId)).isEmpty();
  }

  @Test
  @DisplayName(
      "[JOB-05] (E-16) ACCEPTED 지원 2건 중 1건에 오늘 코드 없이 신고한 근무가 있는 공고를 취소하면 409 ATTENDANCE_UNCHECKED이고 공고, 지원, 근무가 그대로다")
  void jobCancelIsBlockedByUncheckedReport() throws Exception {
    long plainWorker = worker();
    long plain = accepted(List.of(TODAY, TODAY.plusDays(1)), plainWorker);
    long jobId = jobIdOf(plain);
    WorkScheduleFixture.pending(jdbc, plain, plainWorker, TODAY.plusDays(1));
    long reportedWorker = worker();
    jdbc.update("UPDATE job_post_date SET accepted_count = 2 WHERE job_post_id = ?", jobId);
    long reported = ApplicationFixture.insert(jdbc, jobId, reportedWorker, "ACCEPTED");
    WorkScheduleFixture.reportedPending(jdbc, reported, reportedWorker, TODAY, "SELF");

    cancelJob(jobId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ATTENDANCE_UNCHECKED"));

    assertThat(jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("OPEN");
    assertThat(List.of(statusOf(plain), statusOf(reported))).containsOnly("ACCEPTED");
    assertThat(schedules(plain)).hasSize(1);
    assertThat(schedules(reported))
        .singleElement()
        .satisfies(s -> assertThat(s).containsEntry("attendance", "PENDING"));
  }

  @ParameterizedTest
  @CsvSource({"true, ATTENDANCE_UNCHECKED", "false, INVALID_STATE"})
  @DisplayName(
      "[JOB-05] (E-16, E-21) 미처리 신고가 있는 지원과 이의 가능 근무가 있는 지원이 함께 있는 공고를 취소하면 id가 작은 지원의 오류로 409다")
  void jobCancelReturnsErrorOfSmallestApplication(boolean reportedFirst, String code)
      throws Exception {
    long firstWorker = worker();
    long first = accepted(List.of(TODAY), firstWorker);
    long jobId = jobIdOf(first);
    long secondWorker = worker();
    jdbc.update("UPDATE job_post_date SET accepted_count = 2 WHERE job_post_id = ?", jobId);
    long second = ApplicationFixture.insert(jdbc, jobId, secondWorker, "ACCEPTED");
    if (reportedFirst) {
      WorkScheduleFixture.reportedPending(jdbc, first, firstWorker, TODAY, "SELF");
      WorkScheduleFixture.reportedNoShow(jdbc, second, secondWorker, TODAY, "SELF");
    } else {
      WorkScheduleFixture.reportedNoShow(jdbc, first, firstWorker, TODAY, "SELF");
      WorkScheduleFixture.reportedPending(jdbc, second, secondWorker, TODAY, "SELF");
    }

    cancelJob(jobId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(code));
  }

  @ParameterizedTest
  @CsvSource({"3,409", "4,200"})
  @DisplayName(
      "[APP-04] (E-21) 작업일이 남은 지원에 신고된 근무의 노쇼 처리가 있으면 구인자의 취소는 처리한 날 + 3일까지 409이고, 그 하루 뒤부터 200이다")
  void disputableBlocksPosterUntilThreeDaysAfterCheck(int daysAgo, int expected) throws Exception {
    long worker = worker();
    LocalDate checkedOn = TODAY.minusDays(daysAgo);
    long applicationId = accepted(List.of(checkedOn, TODAY.plusDays(5)), worker);
    WorkScheduleFixture.reportedNoShow(
        jdbc, applicationId, worker, checkedOn, "SELF", checkedOn.atTime(23, 59, 59));
    WorkScheduleFixture.pending(jdbc, applicationId, worker, TODAY.plusDays(5));

    ResultActions result = cancel(applicationId, poster).andExpect(status().is(expected));

    if (expected == 409) {
      result.andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }
    assertThat(statusOf(applicationId)).isEqualTo(expected == 200 ? "CANCELED" : "ACCEPTED");
  }

  @Test
  @DisplayName("[APP-04] (E-21) DISPUTED 근무가 있는 지원을 작업자와 구인자가 각각 취소하면 둘 다 409 INVALID_STATE다")
  void disputedBlocksBothParties() throws Exception {
    long worker = worker();
    long applicationId = accepted(List.of(YESTERDAY, TODAY), worker);
    WorkScheduleFixture.attended(jdbc, applicationId, worker, YESTERDAY, "POSTER");
    WorkScheduleFixture.disputed(jdbc, applicationId, worker, posterId, TODAY);

    cancel(applicationId, login("dc-worker" + workerSeq + "@farm.com"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    cancel(applicationId, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(statusOf(applicationId)).isEqualTo("ACCEPTED");
  }

  @Test
  @DisplayName(
      "[APP-01] (E-16, E-21) DISPUTED 근무와 구인자가 처리하지 않은 지난 근무가 함께 있으면 작업자의 취소는 409 INVALID_STATE다")
  void disputedComesBeforeAwaitingPoster() throws Exception {
    long worker = worker();
    long applicationId = accepted(List.of(YESTERDAY.minusDays(1), YESTERDAY, TODAY), worker);
    WorkScheduleFixture.disputed(jdbc, applicationId, worker, posterId, YESTERDAY.minusDays(1));
    WorkScheduleFixture.pending(jdbc, applicationId, worker, YESTERDAY);
    WorkScheduleFixture.pending(jdbc, applicationId, worker, TODAY);

    cancel(applicationId, login("dc-worker" + workerSeq + "@farm.com"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(statusOf(applicationId)).isEqualTo("ACCEPTED");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-21) ACCEPTED 지원 2건 중 1건에 이의 가능 근무가 있는 공고를 구인자가 취소하면 409 INVALID_STATE이고 공고와 두 지원이 그대로이며 JOB_CANCELED 알림이 없다")
  void jobCancelIsRolledBackAsAWhole() throws Exception {
    long plainWorker = worker();
    long plain = accepted(List.of(YESTERDAY, TODAY), plainWorker);
    long jobId = jobIdOf(plain);
    WorkScheduleFixture.attended(jdbc, plain, plainWorker, YESTERDAY, "POSTER");
    WorkScheduleFixture.pending(jdbc, plain, plainWorker, TODAY);
    long disputableWorker = worker();
    jdbc.update("UPDATE job_post_date SET accepted_count = 2 WHERE job_post_id = ?", jobId);
    long disputable = ApplicationFixture.insert(jdbc, jobId, disputableWorker, "ACCEPTED");
    WorkScheduleFixture.attended(jdbc, disputable, disputableWorker, YESTERDAY, "POSTER");
    WorkScheduleFixture.reportedNoShow(jdbc, disputable, disputableWorker, TODAY, "SELF");

    cancelJob(jobId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("OPEN");
    assertThat(statusOf(plain)).isEqualTo("ACCEPTED");
    assertThat(statusOf(disputable)).isEqualTo("ACCEPTED");
    assertThat(schedules(plain))
        .extracting(s -> s.get("attendance"))
        .containsExactly("ATTENDED", "PENDING");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'JOB_CANCELED'", Integer.class))
        .isZero();
  }

  private long worker() {
    workerSeq++;
    return MemberFixture.insert(
        jdbc, encoder, "dc-worker" + workerSeq + "@farm.com", "USER", "ACTIVE");
  }

  private long acceptedWithDisputable(long worker) {
    long applicationId = accepted(List.of(YESTERDAY, TODAY), worker);
    WorkScheduleFixture.attended(jdbc, applicationId, worker, YESTERDAY, "POSTER");
    WorkScheduleFixture.reportedNoShow(jdbc, applicationId, worker, TODAY, "SELF");
    return applicationId;
  }

  private long acceptedWithUncheckedReport(long worker) {
    long applicationId = accepted(List.of(TODAY, TODAY.plusDays(1)), worker);
    WorkScheduleFixture.reportedPending(jdbc, applicationId, worker, TODAY, "SELF");
    WorkScheduleFixture.pending(jdbc, applicationId, worker, TODAY.plusDays(1));
    return applicationId;
  }

  private int workDaysOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT work_days FROM settlement WHERE application_id = ?", Integer.class, applicationId);
  }

  private long accepted(List<LocalDate> workDates, long worker) {
    long jobId =
        JobFixture.insert(jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), workDates);
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    return ApplicationFixture.insert(jdbc, jobId, worker, "ACCEPTED");
  }

  private long jobIdOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT job_post_id FROM job_application WHERE id = ?", Long.class, applicationId);
  }

  private String statusOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private List<Map<String, Object>> schedules(long applicationId) {
    return jdbc.queryForList(
        "SELECT attendance, checked_by FROM work_schedule WHERE application_id = ? ORDER BY work_date",
        applicationId);
  }

  private ResultActions cancel(long applicationId, MockHttpSession session) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/applications/{id}/cancel", applicationId))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(REASON));
  }

  private ResultActions cancelJob(long jobId) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/jobs/{id}/cancel", jobId))
            .session(poster)
            .contentType(MediaType.APPLICATION_JSON)
            .content(REASON));
  }

  private ResultActions check(long applicationId, LocalDate workDate, String attendance)
      throws Exception {
    return mockMvc.perform(
        withToken(
                patch(
                    "/api/schedules/{id}/attendance",
                    WorkScheduleFixture.idOf(jdbc, applicationId, workDate)))
            .session(poster)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"attendance\":\"%s\"}".formatted(attendance)));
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
