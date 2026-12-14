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
  @DisplayName(
      "[APP-04] (E-16) 오늘 CODE로 신고한 근무는 구인자가 지원을 취소해도 ATTENDED(SYSTEM)로 남아 정산 일수에 들고, 오늘 SELF로 신고한 근무는 삭제된다")
  void todayCodeScheduleIsKeptAsAttended() throws Exception {
    long codeWorker = worker();
    long codeApplication = accepted(List.of(TODAY), codeWorker);
    WorkScheduleFixture.reportedPending(jdbc, codeApplication, codeWorker, TODAY, "CODE");
    long selfWorker = worker();
    long selfApplication = accepted(List.of(TODAY), selfWorker);
    WorkScheduleFixture.reportedPending(jdbc, selfApplication, selfWorker, TODAY, "SELF");

    cancel(codeApplication, poster).andExpect(status().isOk());
    cancel(selfApplication, poster).andExpect(status().isOk());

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
    assertThat(schedules(selfApplication)).isEmpty();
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

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/cancel", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content(REASON))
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
