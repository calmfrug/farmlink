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
import org.junit.jupiter.params.provider.NullSource;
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
class ApplicationCancelAcceptedApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime KST_NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private LocalDate today;
  private MockHttpSession worker;
  private MockHttpSession poster;
  private MockHttpSession stranger;
  private int canceledSeq;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "stranger@farm.com", "USER", "ACTIVE");
    worker = login("worker@farm.com");
    poster = login("poster@farm.com");
    stranger = login("stranger@farm.com");
  }

  @Test
  @DisplayName(
      "[APP-02] (E-02) 정원 2가 차서 CLOSED인 공고의 ACCEPTED 지원을 작업자가 취소하면 CANCELED(APPLICANT)이고 accepted_count 1, 공고 OPEN이다")
  void workerCancelReopensClosedJob() throws Exception {
    long jobId = closedJob(2, today.plusDays(2), today.plusDays(3));
    long applicationId = accepted(jobId, workerId, today.plusDays(2), today.plusDays(3));

    cancel(applicationId, worker, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"))
        .andExpect(jsonPath("$.canceledBy").value("APPLICANT"));

    assertThat(jobRow(jobId)).containsEntry("status", "OPEN").containsEntry("accepted_count", 1);
  }

  @Test
  @DisplayName(
      "[APP-02] (E-02) 정원이 찬 CLOSED 공고의 ACCEPTED 지원을 구인자가 취소하면 CANCELED(POSTER)이고 공고 OPEN이다")
  void posterCancelReopensClosedJob() throws Exception {
    long jobId = closedJob(2, today.plusDays(2));
    long applicationId = accepted(jobId, workerId, today.plusDays(2));

    cancel(applicationId, poster, "{\"reason\":\"사정이 생겼습니다.\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"))
        .andExpect(jsonPath("$.canceledBy").value("POSTER"));

    assertThat(jobRow(jobId)).containsEntry("status", "OPEN").containsEntry("accepted_count", 1);
  }

  @Test
  @DisplayName(
      "[APP-02] (E-16) 작업일 D-1, D, D+1의 PENDING 근무를 구인자가 오늘 D에 ACCEPTED 취소하면 D-1은 ATTENDED(SYSTEM)이고 D와 D+1 행은 삭제된다")
  void splitsSchedulesAtToday() throws Exception {
    long jobId = openJob(today.minusDays(1), today, today.plusDays(1));
    long applicationId = accepted(jobId, workerId, today.minusDays(1), today, today.plusDays(1));

    cancel(applicationId, poster, null).andExpect(status().isOk());

    List<Map<String, Object>> rows = schedules(applicationId);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0))
        .containsEntry("work_date", java.sql.Date.valueOf(today.minusDays(1)))
        .containsEntry("attendance", "ATTENDED")
        .containsEntry("checked_by", "SYSTEM");
    assertThat(rows.get(0).get("checked_at")).isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0, 0));
    assertThat(statusOf(applicationId)).isEqualTo("CANCELED");
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = "SELF")
  @DisplayName(
      "[APP-01] (E-16) 구인자가 처리하지 않은 D-1 근무가 있으면(신고 없음, 코드 없이 신고) 작업자의 취소는 409 ATTENDANCE_AWAITING_POSTER이고 근무, 지원, 정산이 그대로다")
  void workerCancelIsBlockedByUncheckedPastSchedule(String checkinType) throws Exception {
    long jobId = openJob(today.minusDays(1), today.plusDays(1));
    long applicationId = acceptedApplication(jobId, workerId);
    pending(applicationId, today.minusDays(1), checkinType);
    pending(applicationId, today.plusDays(1), null);

    cancel(applicationId, worker, null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ATTENDANCE_AWAITING_POSTER"));

    assertThat(schedules(applicationId))
        .hasSize(2)
        .allSatisfy(row -> assertThat(row).containsEntry("attendance", "PENDING"));
    assertThat(statusOf(applicationId)).isEqualTo("ACCEPTED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM settlement WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isZero();
  }

  @Test
  @DisplayName(
      "[APP-01] (E-16) 현장 확인 코드로 신고한 D-1 근무만 PENDING이면 작업자가 취소할 수 있고 D-1은 ATTENDED(SYSTEM)로 1일 정산에 든다")
  void workerMayCancelAfterCodeCheckIn() throws Exception {
    long jobId = openJob(today.minusDays(1), today.plusDays(1));
    long applicationId = acceptedApplication(jobId, workerId);
    pending(applicationId, today.minusDays(1), "CODE");
    pending(applicationId, today.plusDays(1), null);

    cancel(applicationId, worker, null).andExpect(status().isOk());

    assertThat(schedules(applicationId))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("attendance", "ATTENDED")
                .containsEntry("checked_by", "SYSTEM"));
    assertThat(statusOf(applicationId)).isEqualTo("CANCELED");
    assertThat(
            jdbc.queryForObject(
                "SELECT work_days FROM settlement WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[APP-02] (E-16) D-1이 이미 ATTENDED(POSTER)이고 D+1이 PENDING이면 취소 뒤 D-1은 그대로이고 D+1은 삭제되며 지원은 CANCELED다")
  void keepsAlreadyAttended() throws Exception {
    long jobId = openJob(today.minusDays(1), today.plusDays(1));
    long applicationId = acceptedApplication(jobId, workerId);
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, today.minusDays(1), "POSTER");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today.plusDays(1));

    cancel(applicationId, worker, null).andExpect(status().isOk());

    List<Map<String, Object>> rows = schedules(applicationId);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0))
        .containsEntry("attendance", "ATTENDED")
        .containsEntry("checked_by", "POSTER");
    assertThat(statusOf(applicationId)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName(
      "[APP-02] (E-16) 오늘 D 근무가 이미 ATTENDED(POSTER)이고 D+1이 PENDING이면 오늘 D에 취소해도 D는 그대로이고 D+1만 삭제된다")
  void keepsAttendedTodayAndDeletesOnlyPending() throws Exception {
    long jobId = openJob(today, today.plusDays(1));
    long applicationId = acceptedApplication(jobId, workerId);
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, today, "POSTER");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today.plusDays(1));

    cancel(applicationId, worker, null).andExpect(status().isOk());

    List<Map<String, Object>> rows = schedules(applicationId);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0))
        .containsEntry("work_date", java.sql.Date.valueOf(today))
        .containsEntry("attendance", "ATTENDED")
        .containsEntry("checked_by", "POSTER");
    assertThat(statusOf(applicationId)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName("[APP-02] (E-16) 모든 근무가 오늘 이후 PENDING이면 취소 뒤 근무 행이 모두 지워진다")
  void deletesAllFutureSchedules() throws Exception {
    long jobId = openJob(today.plusDays(1), today.plusDays(2), today.plusDays(3));
    long applicationId =
        accepted(jobId, workerId, today.plusDays(1), today.plusDays(2), today.plusDays(3));

    cancel(applicationId, worker, null).andExpect(status().isOk());

    assertThat(schedules(applicationId)).isEmpty();
    assertThat(statusOf(applicationId)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName(
      "[APP-02] (E-16) (D11) 마지막 작업일이 어제인 ACCEPTED 지원을 작업자가 취소하면 409 INVALID_STATE이고 근무와 지원이 그대로다")
  void afterLastWorkDateIsConflict() throws Exception {
    long jobId = openJob(today.minusDays(3), today.minusDays(1));
    long applicationId = accepted(jobId, workerId, today.minusDays(3), today.minusDays(1));

    cancel(applicationId, worker, null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(statusOf(applicationId)).isEqualTo("ACCEPTED");
    assertThat(schedules(applicationId))
        .hasSize(2)
        .allSatisfy(r -> assertThat(r).containsEntry("attendance", "PENDING"));
    assertThat(jobRow(jobId)).containsEntry("accepted_count", 1);
  }

  @Test
  @DisplayName("[APP-02] (E-16) 마지막 작업일이 오늘인 ACCEPTED 지원을 취소하면 200 CANCELED다")
  void onLastWorkDateIsOk() throws Exception {
    long jobId = openJob(today);
    long applicationId = accepted(jobId, workerId, today);

    cancel(applicationId, worker, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"));
  }

  @Test
  @DisplayName("[APP-02] 취소된 ACCEPTED 지원을 조회하면 acceptedAt이 남아 있다")
  void acceptedAtSurvivesCancel() throws Exception {
    long jobId = openJob(today.plusDays(2));
    long applicationId = accepted(jobId, workerId, today.plusDays(2));

    cancel(applicationId, worker, null).andExpect(status().isOk());

    mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"))
        .andExpect(jsonPath("$.acceptedAt").isNotEmpty());
  }

  @Test
  @DisplayName("[APP-02] 당사자가 아닌 USER가 ACCEPTED 지원을 취소하면 403 FORBIDDEN이고 지원과 근무는 그대로다")
  void strangerIsForbidden() throws Exception {
    long jobId = openJob(today.plusDays(2));
    long applicationId = accepted(jobId, workerId, today.plusDays(2));

    cancel(applicationId, stranger, null)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(applicationId)).isEqualTo("ACCEPTED");
    assertThat(schedules(applicationId)).hasSize(1);
  }

  @Test
  @DisplayName(
      "[APP-02] (E-02) 모든 날짜가 차서 CLOSED인 공고에서 고른 날짜가 둘인 ACCEPTED 지원을 취소하면 공고는 OPEN이고 그 두 날짜의 수락 인원만 1씩 줄고 나머지 날짜는 그대로다")
  void cancelDecreasesOnlyChosenDates() throws Exception {
    LocalDate d1 = today.plusDays(2);
    LocalDate d2 = today.plusDays(3);
    LocalDate d3 = today.plusDays(4);
    long jobId = closedJob(1, d1, d2, d3);
    long applicationId =
        ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED", List.of(d1, d2));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, d1);
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, d2);

    cancel(applicationId, worker, null).andExpect(status().isOk());

    assertThat(jobRow(jobId)).containsEntry("status", "OPEN");
    assertThat(
            jdbc.queryForList(
                "SELECT accepted_count FROM job_post_date WHERE job_post_id = ? ORDER BY"
                    + " work_date",
                Integer.class,
                jobId))
        .containsExactly(0, 0, 1);
  }

  @Test
  @DisplayName(
      "[APP-01] 같은 공고에서 최근 7일 안에 구인자가 수락을 3번 취소했으면 네 번째 수락 취소는 409 ACCEPT_CANCEL_LIMIT이고 지원은 ACCEPTED 그대로다")
  void posterAcceptCancelOverLimitIsRejected() throws Exception {
    long jobId = openJob(today.plusDays(2));
    posterCanceledAccepted(jobId, 3, KST_NOW.minusDays(7).plusSeconds(1));
    long applicationId = accepted(jobId, workerId, today.plusDays(2));

    cancel(applicationId, poster, null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ACCEPT_CANCEL_LIMIT"));

    assertThat(statusOf(applicationId)).isEqualTo("ACCEPTED");
    assertThat(schedules(applicationId)).hasSize(1);
  }

  @Test
  @DisplayName("[APP-01] 구인자의 수락 취소 3건이 꼭 7일 전이면 기간 밖이라 수락 취소가 200이다")
  void posterAcceptCancelsOlderThanSevenDaysAreNotCounted() throws Exception {
    long jobId = openJob(today.plusDays(2));
    posterCanceledAccepted(jobId, 3, KST_NOW.minusDays(7));
    long applicationId = accepted(jobId, workerId, today.plusDays(2));

    cancel(applicationId, poster, null).andExpect(status().isOk());

    assertThat(statusOf(applicationId)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName("[APP-01] 최근 7일 안 구인자의 수락 취소가 2건이면 세 번째 수락 취소는 200이다")
  void posterAcceptCancelBelowLimitIsAllowed() throws Exception {
    long jobId = openJob(today.plusDays(2));
    posterCanceledAccepted(jobId, 2, KST_NOW.minusDays(1));
    long applicationId = accepted(jobId, workerId, today.plusDays(2));

    cancel(applicationId, poster, null).andExpect(status().isOk());

    assertThat(statusOf(applicationId)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName(
      "[APP-01] 구인자의 수락 취소 2건에 더해 수락 전 APPLIED 취소, 작업자의 취소, 다른 공고의 수락 취소가 있어도 세지 않아 구인자의 수락 취소가 200이다")
  void onlyPosterAcceptCancelsOfThisJobAreCounted() throws Exception {
    long jobId = openJob(today.plusDays(2));
    long otherJobId = openJob(today.plusDays(3));
    posterCanceledAccepted(otherJobId, 3, KST_NOW.minusDays(1));
    posterCanceledAccepted(jobId, 2, KST_NOW.minusDays(1));
    long applied = canceledApplication(jobId, "POSTER", null, KST_NOW.minusDays(1));
    long byWorker =
        canceledApplication(jobId, "APPLICANT", KST_NOW.minusDays(2), KST_NOW.minusDays(1));
    long applicationId = accepted(jobId, workerId, today.plusDays(2));

    cancel(applicationId, poster, null).andExpect(status().isOk());

    assertThat(statusOf(applicationId)).isEqualTo("CANCELED");
    assertThat(List.of(statusOf(applied), statusOf(byWorker))).containsOnly("CANCELED");
  }

  @Test
  @DisplayName("[APP-01] 최근 7일 안에 구인자가 수락을 3번 취소한 공고에서도 작업자는 자기 수락을 취소할 수 있다")
  void workerCancelIsNotLimited() throws Exception {
    long jobId = openJob(today.plusDays(2));
    posterCanceledAccepted(jobId, 3, KST_NOW.minusDays(1));
    long applicationId = accepted(jobId, workerId, today.plusDays(2));

    cancel(applicationId, worker, null).andExpect(status().isOk());

    assertThat(statusOf(applicationId)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName("[APP-01] 최근 7일 안에 구인자가 수락을 3번 취소한 공고에서도 구인자는 APPLIED 지원을 취소할 수 있다")
  void posterAppliedCancelIsNotLimited() throws Exception {
    long jobId = openJob(today.plusDays(2));
    posterCanceledAccepted(jobId, 3, KST_NOW.minusDays(1));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    cancel(applicationId, poster, null).andExpect(status().isOk());

    assertThat(statusOf(applicationId)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName("[APP-01] 최근 7일 안에 구인자가 수락을 3번 취소한 공고도 공고 취소는 되고 ACCEPTED 지원이 CANCELED가 된다")
  void jobCancelIsNotLimited() throws Exception {
    long jobId = openJob(today.plusDays(2));
    posterCanceledAccepted(jobId, 3, KST_NOW.minusDays(1));
    long applicationId = accepted(jobId, workerId, today.plusDays(2));

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/cancel", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
        .andExpect(status().isOk());

    assertThat(statusOf(applicationId)).isEqualTo("CANCELED");
    assertThat(jobRow(jobId)).containsEntry("status", "CANCELED");
  }

  private void posterCanceledAccepted(long jobId, int count, LocalDateTime canceledAt) {
    for (int i = 0; i < count; i++) {
      canceledApplication(jobId, "POSTER", canceledAt.minusDays(1), canceledAt);
    }
  }

  private long canceledApplication(
      long jobId, String canceledBy, LocalDateTime acceptedAt, LocalDateTime canceledAt) {
    long applicant =
        MemberFixture.insert(
            jdbc, encoder, "canceled" + (++canceledSeq) + "@farm.com", "USER", "ACTIVE");
    long id = ApplicationFixture.insert(jdbc, jobId, applicant, "CANCELED");
    jdbc.update(
        "UPDATE job_application SET canceled_by = ?, accepted_at = ?, canceled_at = ? WHERE id = ?",
        canceledBy,
        acceptedAt,
        canceledAt,
        id);
    return id;
  }

  private long openJob(LocalDate... dates) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(dates));
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    return jobId;
  }

  private long closedJob(int headcount, LocalDate... dates) {
    long jobId = openJob(dates);
    jdbc.update(
        "UPDATE job_post SET status = 'CLOSED', headcount = ? WHERE id = ?", headcount, jobId);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ?", headcount, jobId);
    return jobId;
  }

  private long accepted(long jobId, long applicantId, LocalDate... dates) {
    long applicationId = acceptedApplication(jobId, applicantId);
    for (LocalDate date : dates) {
      WorkScheduleFixture.pending(jdbc, applicationId, applicantId, date);
    }
    return applicationId;
  }

  private long acceptedApplication(long jobId, long applicantId) {
    long applicationId = ApplicationFixture.insert(jdbc, jobId, applicantId, "ACCEPTED");
    jdbc.update(
        "UPDATE job_application SET accepted_at = '2031-03-25 10:00:00', decided_at ="
            + " '2031-03-25 10:00:00' WHERE id = ?",
        applicationId);
    return applicationId;
  }

  private void pending(long applicationId, LocalDate workDate, String checkinType) {
    if (checkinType == null) {
      WorkScheduleFixture.pending(jdbc, applicationId, workerId, workDate);
    } else {
      WorkScheduleFixture.reportedPending(jdbc, applicationId, workerId, workDate, checkinType);
    }
  }

  private Map<String, Object> jobRow(long jobId) {
    return jdbc.queryForMap(
        "SELECT status, (SELECT MAX(accepted_count) FROM job_post_date d WHERE d.job_post_id ="
            + " job_post.id) AS accepted_count FROM job_post WHERE id = ?",
        jobId);
  }

  private List<Map<String, Object>> schedules(long applicationId) {
    return jdbc.queryForList(
        "SELECT work_date, attendance, checked_by, checked_at FROM work_schedule WHERE"
            + " application_id = ? ORDER BY work_date",
        applicationId);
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
