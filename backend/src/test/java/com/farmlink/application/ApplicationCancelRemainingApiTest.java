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
class ApplicationCancelRemainingApiTest extends SpyBeansIntegrationTestBase {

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

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = "SELF")
  @DisplayName(
      "[APP-01] (E-16) 구인자가 처리하지 않은 D-1 근무(신고 없음, 코드 없이 신고)가 있을 때 작업자가 남은 날을 취소하면 오늘부터의 근무와 고른 날짜와 수락 인원만 빠지고 지원과 D-1 근무는 그대로다")
  void removesOnlyRemainingDays(String checkinType) throws Exception {
    long jobId = openJob(today.minusDays(1), today, today.plusDays(1));
    long applicationId = acceptedApplication(jobId, workerId);
    pending(applicationId, today.minusDays(1), checkinType);
    pending(applicationId, today, "SELF");
    pending(applicationId, today.plusDays(1), null);

    cancelRemaining(applicationId, worker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.workDates.length()").value(1))
        .andExpect(jsonPath("$.workDates[0]").value(today.minusDays(1).toString()));

    assertThat(schedules(applicationId))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("work_date", java.sql.Date.valueOf(today.minusDays(1)))
                .containsEntry("attendance", "PENDING"));
    assertThat(acceptedCounts(jobId)).containsExactly(1, 0, 0);
    assertThat(settlementCount(applicationId)).isZero();
  }

  @Test
  @DisplayName(
      "[NOT-02] (E-19) 작업자가 남은 날을 취소하면 구인자에게 지난 근무를 처리해 달라는 REMAINING_DAYS_CANCELED 알림이 한 건 생긴다")
  void notifiesPosterToCheckPastDays() throws Exception {
    long applicationId = awaitingPoster(openJob(today.minusDays(1), today.plusDays(1)));

    cancelRemaining(applicationId, worker).andExpect(status().isOk());

    assertThat(
            jdbc.queryForList("SELECT member_id, type, application_id, message FROM notification"))
        .singleElement()
        .satisfies(row -> {
          assertThat(row)
              .containsEntry("member_id", posterId)
              .containsEntry("type", "REMAINING_DAYS_CANCELED")
              .containsEntry("application_id", applicationId);
          assertThat((String) row.get("message")).contains("처리하지 않은 지난 근무를 출근 체크에서 처리해 주세요");
        });
  }

  @Test
  @DisplayName("[APP-04] (E-10) 남은 날을 취소한 뒤 구인자가 D-1을 출근으로 처리하면 지원이 COMPLETED가 되고 1일 정산이 생긴다")
  void posterFinishesPastDayAfterwards() throws Exception {
    long applicationId = awaitingPoster(openJob(today.minusDays(1), today.plusDays(1)));
    cancelRemaining(applicationId, worker).andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(
                    patch(
                        "/api/schedules/{id}/attendance",
                        WorkScheduleFixture.idOf(jdbc, applicationId, today.minusDays(1))))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"attendance\":\"ATTENDED\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicationStatus").value("COMPLETED"));

    assertThat(
            jdbc.queryForObject(
                "SELECT work_days FROM settlement WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[APP-01] (E-16) 남은 날을 취소한 뒤 구인자가 지원을 취소해도 이미 뺀 날짜의 수락 인원은 다시 줄지 않는다")
  void posterCancelAfterwardsKeepsCount() throws Exception {
    long jobId = openJob(today.minusDays(1), today.plusDays(1));
    jdbc.update("UPDATE job_post_date SET accepted_count = 2 WHERE job_post_id = ?", jobId);
    long applicationId = awaitingPoster(jobId);
    cancelRemaining(applicationId, worker).andExpect(status().isOk());

    mockMvc
        .perform(withToken(post("/api/applications/{id}/cancel", applicationId)).session(poster))
        .andExpect(status().isOk());

    assertThat(acceptedCounts(jobId)).containsExactly(1, 1);
  }

  @Test
  @DisplayName("[APP-01] (E-20) 오늘 현장 확인 코드로 신고한 근무는 남은 날 취소가 지우지 않고 PENDING으로 남긴다")
  void keepsTodayCheckedInWithCode() throws Exception {
    long jobId = openJob(today.minusDays(1), today, today.plusDays(1));
    long applicationId = acceptedApplication(jobId, workerId);
    pending(applicationId, today.minusDays(1), null);
    pending(applicationId, today, "CODE");
    pending(applicationId, today.plusDays(1), null);

    cancelRemaining(applicationId, worker).andExpect(status().isOk());

    assertThat(schedules(applicationId))
        .extracting(row -> row.get("work_date"))
        .containsExactly(java.sql.Date.valueOf(today.minusDays(1)), java.sql.Date.valueOf(today));
    assertThat(acceptedCounts(jobId)).containsExactly(1, 1, 0);
  }

  @Test
  @DisplayName("[APP-01] (E-16) 구인자를 기다리는 지난 근무가 없으면 남은 날 취소는 409 INVALID_STATE이고 근무가 그대로다")
  void withoutAwaitingDayIsConflict() throws Exception {
    long applicationId = acceptedApplication(openJob(today.plusDays(1)), workerId);
    pending(applicationId, today.plusDays(1), null);

    assertConflictAndUnchanged(applicationId);
  }

  @Test
  @DisplayName("[APP-01] (E-16) 지난 근무만 남아 취소할 날이 없으면 남은 날 취소는 409 INVALID_STATE이고 근무가 그대로다")
  void withoutRemainingDayIsConflict() throws Exception {
    long applicationId =
        acceptedApplication(openJob(today.minusDays(1), today.plusDays(1)), workerId);
    pending(applicationId, today.minusDays(1), null);

    assertConflictAndUnchanged(applicationId);
  }

  @Test
  @DisplayName("[APP-04] (E-21) 이의 중인 근무가 있으면 남은 날 취소는 409 INVALID_STATE이고 근무가 그대로다")
  void disputedIsConflict() throws Exception {
    long applicationId =
        acceptedApplication(
            openJob(today.minusDays(2), today.minusDays(1), today.plusDays(1)), workerId);
    WorkScheduleFixture.disputed(jdbc, applicationId, workerId, posterId, today.minusDays(2));
    pending(applicationId, today.minusDays(1), null);
    pending(applicationId, today.plusDays(1), null);

    assertConflictAndUnchanged(applicationId);
  }

  @Test
  @DisplayName("[APP-01] 구인자가 남은 날 취소를 부르면 403 FORBIDDEN이고, 없는 지원이면 404 NOT_FOUND다")
  void onlyApplicantMayCancelRemaining() throws Exception {
    long applicationId = awaitingPoster(openJob(today.minusDays(1), today.plusDays(1)));

    cancelRemaining(applicationId, poster)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    cancelRemaining(987654321L, worker)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(schedules(applicationId)).hasSize(2);
  }

  private void assertConflictAndUnchanged(long applicationId) throws Exception {
    List<Map<String, Object>> before = schedules(applicationId);

    cancelRemaining(applicationId, worker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(schedules(applicationId)).isEqualTo(before);
  }

  private long awaitingPoster(long jobId) {
    long applicationId = acceptedApplication(jobId, workerId);
    pending(applicationId, today.minusDays(1), null);
    pending(applicationId, today.plusDays(1), null);
    return applicationId;
  }

  private ResultActions cancelRemaining(long applicationId, MockHttpSession session)
      throws Exception {
    return mockMvc.perform(
        withToken(post("/api/applications/{id}/cancel-remaining", applicationId)).session(session));
  }

  private List<Map<String, Object>> schedules(long applicationId) {
    return jdbc.queryForList(
        "SELECT work_date, attendance, checked_by FROM work_schedule WHERE application_id = ?"
            + " ORDER BY work_date",
        applicationId);
  }

  private List<Integer> acceptedCounts(long jobId) {
    return jdbc.queryForList(
        "SELECT accepted_count FROM job_post_date WHERE job_post_id = ? ORDER BY work_date",
        Integer.class,
        jobId);
  }

  private int settlementCount(long applicationId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM settlement WHERE application_id = ?", Integer.class, applicationId);
  }

  private long openJob(LocalDate... dates) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(dates));
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    return jobId;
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
