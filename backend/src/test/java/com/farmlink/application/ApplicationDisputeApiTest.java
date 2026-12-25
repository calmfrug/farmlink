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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicationDisputeApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final String REASON = "현장에 도착해서 출근을 신고했습니다.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private MockHttpSession worker;
  private MockHttpSession poster;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    worker = login("worker@farm.com");
    poster = login("poster@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-21) SELF로 신고했고 구인자가 NO_SHOW로 처리한 근무에 작업자가 사유와 함께 이의를 내면 200이고 DISPUTED, checkedBy POSTER 그대로, 이의가 RECEIVED이고 no_show_at이 노쇼 처리 시각이다")
  void workerDisputes() throws Exception {
    long scheduleId = reportedNoShow(TODAY);

    dispute(scheduleId, worker, REASON)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.attendance").value("DISPUTED"))
        .andExpect(jsonPath("$.checkedBy").value("POSTER"))
        .andExpect(jsonPath("$.disputable").value(false))
        .andExpect(jsonPath("$.dispute.status").value("RECEIVED"))
        .andExpect(jsonPath("$.dispute.reason").value(REASON));

    assertThat(
            jdbc.queryForObject(
                "SELECT CONCAT(attendance, '/', checked_by) FROM work_schedule WHERE id = ?",
                String.class,
                scheduleId))
        .isEqualTo("DISPUTED/POSTER");
    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT status, reason, no_show_at, worker_id, poster_id, created_at"
                + " FROM attendance_dispute WHERE schedule_id = ?",
            scheduleId);
    assertThat(row)
        .containsEntry("status", "RECEIVED")
        .containsEntry("reason", REASON)
        .containsEntry("no_show_at", LocalDateTime.of(2031, 4, 1, 10, 0))
        .containsEntry("worker_id", workerId)
        .containsEntry("poster_id", posterId)
        .containsEntry("created_at", LocalDateTime.of(2031, 4, 1, 12, 0));
  }

  @Test
  @DisplayName(
      "[APP-04] (E-21) 마지막 작업일 3일 뒤에 노쇼로 처리했고 그날 + 3일이 오늘이면 이의가 200이고, 오늘이 하루 뒤면 409 INVALID_STATE이며 message가 기한 문구다")
  void deadlineBoundary() throws Exception {
    long onDeadline = reportedNoShow(TODAY.minusDays(6));
    checkedAt(onDeadline, TODAY.minusDays(3).atTime(23, 59, 59));

    dispute(onDeadline, worker, REASON).andExpect(status().isOk());

    doReturn(NOW.plusSeconds(24 * 3600)).when(clock).instant();
    long pastDeadline = reportedNoShow(TODAY.minusDays(6), "late-worker@farm.com");
    checkedAt(pastDeadline, TODAY.minusDays(3).atTime(23, 59, 59));

    dispute(pastDeadline, login("late-worker@farm.com"), REASON)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value("이의 제기 기한이 지났습니다."));
    assertThat(attendanceOf(pastDeadline)).isEqualTo("NO_SHOW");
  }

  @Test
  @DisplayName("[APP-04] reason이 1자, 공백만, 501자이면 이의는 400 INVALID_INPUT(field reason)이고 근무가 바뀌지 않는다")
  void invalidReason() throws Exception {
    long scheduleId = reportedNoShow(TODAY);

    Map<String, String> messages =
        Map.of(
            "가",
            "사유는 2~500자로 입력하세요.",
            "   ",
            "필수 항목입니다. 값을 입력하거나 고르세요.",
            "가".repeat(501),
            "사유는 2~500자로 입력하세요.");
    for (Map.Entry<String, String> invalid : messages.entrySet()) {
      dispute(scheduleId, worker, invalid.getKey())
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
          .andExpect(jsonPath("$.fieldErrors[0].message").value(invalid.getValue()));
    }

    assertThat(attendanceOf(scheduleId)).isEqualTo("NO_SHOW");
  }

  @Test
  @DisplayName("[APP-04] 그 공고의 구인자와 ADMIN이 이의를 내면 각각 403 FORBIDDEN이고 근무가 바뀌지 않는다")
  void onlyWorkerDisputes() throws Exception {
    long scheduleId = reportedNoShow(TODAY);

    for (MockHttpSession session : List.of(poster, admin)) {
      dispute(scheduleId, session, REASON)
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    assertThat(attendanceOf(scheduleId)).isEqualTo("NO_SHOW");
  }

  @Test
  @DisplayName("[APP-04] 없는 근무 id에 이의를 내면 404 NOT_FOUND다")
  void missingSchedule() throws Exception {
    dispute(999_999L, worker, REASON)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName(
      "[APP-04] 이의를 낸 근무를 작업자와 구인자가 조회하면 dispute에 id, status RECEIVED, reason, createdAt이 있다")
  void disputeIsVisibleToBothParties() throws Exception {
    long scheduleId = reportedNoShow(TODAY);
    long applicationId = applicationOf(scheduleId);
    dispute(scheduleId, worker, REASON).andExpect(status().isOk());
    long disputeId =
        jdbc.queryForObject(
            "SELECT id FROM attendance_dispute WHERE schedule_id = ?", Long.class, scheduleId);

    for (MockHttpSession session : List.of(worker, poster)) {
      mockMvc
          .perform(
              withToken(get("/api/applications/{id}/schedules", applicationId)).session(session))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$[0].attendance").value("DISPUTED"))
          .andExpect(jsonPath("$[0].dispute.id").value(disputeId))
          .andExpect(jsonPath("$[0].dispute.status").value("RECEIVED"))
          .andExpect(jsonPath("$[0].dispute.reason").value(REASON))
          .andExpect(jsonPath("$[0].dispute.createdAt").value("2031-04-01T12:00:00+09:00"));
    }
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 이의 가능 근무에 작업자가 이의를 내면 구인자에게 ATTENDANCE_DISPUTED가 한 건 생긴다")
  void posterIsNotifiedOfDispute() throws Exception {
    long scheduleId = reportedNoShow(TODAY);

    dispute(scheduleId, worker, REASON).andExpect(status().isOk());

    assertThat(notifications(posterId))
        .singleElement()
        .satisfies(n -> {
          assertThat(n).containsEntry("type", "ATTENDANCE_DISPUTED");
          assertThat(n.get("message").toString()).contains("사과 수확 일손").contains("4/1");
          assertThat(n).containsEntry("application_id", applicationOf(scheduleId));
        });
    assertThat(notifications(workerId)).isEmpty();
  }

  @Test
  @DisplayName("[NOT-02] 이의가 409로 실패하면 알림이 생기지 않는다")
  void failedDisputeCreatesNoNotification() throws Exception {
    long scheduleId = reportedNoShow(TODAY);
    jdbc.update(
        "UPDATE work_schedule SET checkin_at = NULL, checkin_type = NULL WHERE id = ?", scheduleId);

    dispute(scheduleId, worker, REASON).andExpect(status().isConflict());

    assertThat(notifications(posterId)).isEmpty();
  }

  private long reportedNoShow(LocalDate workDate) {
    return reportedNoShow(workDate, "worker@farm.com");
  }

  private long reportedNoShow(LocalDate workDate, String workerEmail) {
    long applicantId =
        workerEmail.equals("worker@farm.com")
            ? workerId
            : MemberFixture.insert(jdbc, encoder, workerEmail, "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, applicantId, "ACCEPTED");
    WorkScheduleFixture.reportedNoShow(jdbc, applicationId, applicantId, workDate, "SELF");
    return WorkScheduleFixture.idOf(jdbc, applicationId, workDate);
  }

  private void checkedAt(long scheduleId, LocalDateTime checkedAt) {
    jdbc.update("UPDATE work_schedule SET checked_at = ? WHERE id = ?", checkedAt, scheduleId);
  }

  private long applicationOf(long scheduleId) {
    return jdbc.queryForObject(
        "SELECT application_id FROM work_schedule WHERE id = ?", Long.class, scheduleId);
  }

  private String attendanceOf(long scheduleId) {
    return jdbc.queryForObject(
        "SELECT attendance FROM work_schedule WHERE id = ?", String.class, scheduleId);
  }

  private List<Map<String, Object>> notifications(long memberId) {
    return jdbc.queryForList(
        "SELECT type, message, application_id FROM notification WHERE member_id = ?", memberId);
  }

  private ResultActions dispute(long scheduleId, MockHttpSession session, String reason)
      throws Exception {
    return mockMvc.perform(
        withToken(post("/api/schedules/{id}/dispute", scheduleId))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"%s\"}".formatted(reason)));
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
