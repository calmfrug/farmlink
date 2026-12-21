package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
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
class AttendanceDisputeAdminApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final String COMMENT = "현장 기록을 확인했습니다.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private long adminId;
  private MockHttpSession admin;
  private MockHttpSession worker;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("admin@farm.com");
    worker = login("worker@farm.com");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-21) RECEIVED 이의를 comment와 함께 인정하면 200이고 근무는 ATTENDED, checkedBy ADMIN, checkedAt은 Clock 시각이며 이의는 ACCEPTED이고 admin_id, admin_comment, processed_at이 남는다")
  void acceptConfirmsAttendance() throws Exception {
    Dispute dispute = disputed(TODAY);

    resolve(dispute.id(), "accept", COMMENT)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.adminComment").value(COMMENT))
        .andExpect(jsonPath("$.admin.id").value(adminId))
        .andExpect(jsonPath("$.processedAt").value("2031-04-01T12:00:00+09:00"))
        .andExpect(jsonPath("$.schedules[0].attendance").value("ATTENDED"))
        .andExpect(jsonPath("$.schedules[0].checkedBy").value("ADMIN"));

    assertThat(
            jdbc.queryForMap(
                "SELECT attendance, checked_by, checked_at FROM work_schedule WHERE id = ?",
                dispute.scheduleId()))
        .containsEntry("attendance", "ATTENDED")
        .containsEntry("checked_by", "ADMIN")
        .containsEntry("checked_at", LocalDateTime.of(2031, 4, 1, 12, 0));
    assertThat(
            jdbc.queryForMap(
                "SELECT status, admin_id, admin_comment, processed_at FROM attendance_dispute"
                    + " WHERE id = ?",
                dispute.id()))
        .containsEntry("status", "ACCEPTED")
        .containsEntry("admin_id", adminId)
        .containsEntry("admin_comment", COMMENT)
        .containsEntry("processed_at", LocalDateTime.of(2031, 4, 1, 12, 0));
  }

  @Test
  @DisplayName(
      "[APP-04] (E-21) RECEIVED 이의를 기각하면 200이고 근무는 NO_SHOW, checkedBy ADMIN이며 이의는 DISMISSED다")
  void dismissConfirmsNoShow() throws Exception {
    Dispute dispute = disputed(TODAY);

    resolve(dispute.id(), "dismiss", COMMENT)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DISMISSED"));

    assertThat(
            jdbc.queryForMap(
                "SELECT attendance, checked_by, checked_at FROM work_schedule WHERE id = ?",
                dispute.scheduleId()))
        .containsEntry("attendance", "NO_SHOW")
        .containsEntry("checked_by", "ADMIN")
        .containsEntry("checked_at", LocalDateTime.of(2031, 4, 1, 12, 0));
    assertThat(statusOf(dispute.id())).isEqualTo("DISMISSED");
  }

  @Test
  @DisplayName("[APP-04] ACCEPTED 또는 DISMISSED 이의를 다시 판정하면 409 INVALID_STATE이고 결과가 바뀌지 않는다")
  void resolvedDisputeCannotBeResolvedAgain() throws Exception {
    Dispute accepted = disputed(TODAY);
    Dispute dismissed = disputed(TODAY.minusDays(1));
    resolve(accepted.id(), "accept", COMMENT).andExpect(status().isOk());
    resolve(dismissed.id(), "dismiss", COMMENT).andExpect(status().isOk());

    for (String action : List.of("accept", "dismiss")) {
      for (Dispute dispute : List.of(accepted, dismissed)) {
        resolve(dispute.id(), action, COMMENT)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));
      }
    }

    assertThat(statusOf(accepted.id())).isEqualTo("ACCEPTED");
    assertThat(statusOf(dismissed.id())).isEqualTo("DISMISSED");
  }

  @Test
  @DisplayName("[APP-04] comment가 없거나 1자이면 판정은 400 INVALID_INPUT(field comment)이고 이의가 바뀌지 않는다")
  void invalidComment() throws Exception {
    Dispute dispute = disputed(TODAY);

    mockMvc
        .perform(
            withToken(post("/api/admin/attendance-disputes/{id}/accept", dispute.id()))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("comment"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("필수 항목입니다. 값을 입력하거나 고르세요."));
    resolve(dispute.id(), "dismiss", "가")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("comment"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("사유는 2~500자로 입력하세요."));

    assertThat(statusOf(dispute.id())).isEqualTo("RECEIVED");
  }

  @Test
  @DisplayName("[APP-04] 없는 이의 id의 상세와 판정은 404 NOT_FOUND다")
  void missingDispute() throws Exception {
    mockMvc
        .perform(withToken(get("/api/admin/attendance-disputes/{id}", 999_999L)).session(admin))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    for (String action : List.of("accept", "dismiss")) {
      resolve(999_999L, action, COMMENT)
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
  }

  @Test
  @DisplayName("[APP-04] 일반회원이 이의 목록, 상세, 판정을 호출하면 각각 403 FORBIDDEN이고 이의가 바뀌지 않는다")
  void userIsForbidden() throws Exception {
    Dispute dispute = disputed(TODAY);

    mockMvc
        .perform(withToken(get("/api/admin/attendance-disputes")).session(worker))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(
            withToken(get("/api/admin/attendance-disputes/{id}", dispute.id())).session(worker))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    for (String action : List.of("accept", "dismiss")) {
      resolveAs(worker, dispute.id(), action, COMMENT)
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    assertThat(statusOf(dispute.id())).isEqualTo("RECEIVED");
  }

  @Test
  @DisplayName(
      "[APP-04] RECEIVED 2건, ACCEPTED 1건이면 status=RECEIVED 목록은 2건이 created_at 내림차순이고 status 없이는 3건이다")
  void listFiltersAndSorts() throws Exception {
    Dispute older = disputed(TODAY.minusDays(1));
    Dispute newer = disputed(TODAY);
    Dispute done = disputed(TODAY.minusDays(2));
    setCreatedAt(older.id(), "2031-04-01 09:00:00");
    setCreatedAt(newer.id(), "2031-04-01 11:00:00");
    setCreatedAt(done.id(), "2031-04-01 10:00:00");
    resolve(done.id(), "accept", COMMENT).andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(get("/api/admin/attendance-disputes").param("status", "RECEIVED"))
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].id").value(newer.id()))
        .andExpect(jsonPath("$.content[1].id").value(older.id()))
        .andExpect(jsonPath("$.content[0].status").value("RECEIVED"))
        .andExpect(jsonPath("$.content[0].scheduleId").value(newer.scheduleId()))
        .andExpect(jsonPath("$.content[0].applicationId").value(newer.applicationId()))
        .andExpect(jsonPath("$.content[0].workDate").value("2031-04-01"))
        .andExpect(jsonPath("$.content[0].job.title").value("사과 수확 일손"))
        .andExpect(jsonPath("$.content[0].poster.id").value(posterId))
        .andExpect(jsonPath("$.content[0].worker.id").value(workerId))
        .andExpect(jsonPath("$.content[0].createdAt").value("2031-04-01T11:00:00+09:00"))
        .andExpect(jsonPath("$.content[0].processedAt").value(nullValue()));
    mockMvc
        .perform(withToken(get("/api/admin/attendance-disputes")).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.content[0].id").value(newer.id()))
        .andExpect(jsonPath("$.content[1].id").value(done.id()))
        .andExpect(jsonPath("$.content[2].id").value(older.id()));
  }

  @Test
  @DisplayName("[APP-04] 첫 쪽이 가득 차면 이의 건수는 status 조건을 적용한 수다")
  void listCountAppliesStatus() throws Exception {
    disputed(TODAY.minusDays(1));
    disputed(TODAY);
    Dispute done = disputed(TODAY.minusDays(2));
    resolve(done.id(), "accept", COMMENT).andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(get("/api/admin/attendance-disputes").param("status", "RECEIVED"))
                .param("size", "1")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName(
      "[APP-04] 이의 상세는 startTime, checkinAt, checkinType, noShowAt, reason과 그 지원의 근무 전체를 주고 schedules의 checkinCode는 null이다")
  void detailShowsRecordAndAllSchedules() throws Exception {
    Dispute dispute = disputed(TODAY);
    WorkScheduleFixture.pending(jdbc, dispute.applicationId(), workerId, TODAY.plusDays(1));

    mockMvc
        .perform(withToken(get("/api/admin/attendance-disputes/{id}", dispute.id())).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(dispute.id()))
        .andExpect(jsonPath("$.status").value("RECEIVED"))
        .andExpect(jsonPath("$.reason").value("출근했습니다."))
        .andExpect(jsonPath("$.startTime").value("08:00:00"))
        .andExpect(jsonPath("$.checkinAt").value("2031-04-01T08:30:00+09:00"))
        .andExpect(jsonPath("$.checkinType").value("SELF"))
        .andExpect(jsonPath("$.noShowAt").value("2031-04-01T10:00:00+09:00"))
        .andExpect(jsonPath("$.admin").value(nullValue()))
        .andExpect(jsonPath("$.schedules.length()").value(2))
        .andExpect(jsonPath("$.schedules[0].attendance").value("DISPUTED"))
        .andExpect(jsonPath("$.schedules[0].dispute.id").value(dispute.id()))
        .andExpect(jsonPath("$.schedules[0].checkinCode").value(nullValue()))
        .andExpect(jsonPath("$.schedules[1].attendance").value("PENDING"))
        .andExpect(jsonPath("$.schedules[1].checkinCode").value(nullValue()))
        .andExpect(jsonPath("$.schedules[1].checkinAvailable").value(false))
        .andExpect(jsonPath("$.schedules[1].codeInputAvailable").value(false))
        .andExpect(jsonPath("$.schedules[1].disputable").value(false));
  }

  @Test
  @DisplayName("[APP-04] 작업자가 정지된 상태의 RECEIVED 이의도 판정은 200이다(회원 상태를 보지 않음)")
  void suspendedWorkerDisputeIsResolved() throws Exception {
    Dispute dispute = disputed(TODAY);
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", workerId);

    resolve(dispute.id(), "accept", COMMENT).andExpect(status().isOk());

    assertThat(statusOf(dispute.id())).isEqualTo("ACCEPTED");
  }

  @Test
  @DisplayName(
      "[NOT-02] (E-19) RECEIVED 이의를 인정하면 구인자에게 DISPUTE_RESULT_TO_POSTER, 작업자에게 DISPUTE_RESULT_TO_WORKER가 한 건씩 생기고 message에 인정했습니다가 있다. 기각이면 기각했습니다다")
  void resolveNotifiesBothParties() throws Exception {
    Dispute accepted = disputed(TODAY);
    resolve(accepted.id(), "accept", COMMENT).andExpect(status().isOk());

    assertThat(notifications(posterId))
        .singleElement()
        .satisfies(n -> {
          assertThat(n).containsEntry("type", "DISPUTE_RESULT_TO_POSTER");
          assertThat(n.get("message").toString())
              .isEqualTo("\"사과 수확 일손\" 공고 4/1 근무의 이의를 관리자가 인정했습니다.");
          assertThat(n).containsEntry("application_id", accepted.applicationId());
        });
    assertThat(notifications(workerId))
        .singleElement()
        .satisfies(n -> {
          assertThat(n).containsEntry("type", "DISPUTE_RESULT_TO_WORKER");
          assertThat(n.get("message").toString()).contains("인정했습니다");
        });

    jdbc.update("DELETE FROM notification");
    Dispute dismissed = disputed(TODAY.minusDays(1));
    resolve(dismissed.id(), "dismiss", COMMENT).andExpect(status().isOk());

    assertThat(notifications(posterId))
        .singleElement()
        .satisfies(n -> assertThat(n.get("message").toString()).contains("기각했습니다"));
    assertThat(notifications(workerId))
        .singleElement()
        .satisfies(n -> assertThat(n.get("message").toString()).contains("기각했습니다"));
  }

  @Test
  @DisplayName("[NOT-02] 이의 판정이 409로 실패하면 알림이 생기지 않는다")
  void failedResolveCreatesNoNotification() throws Exception {
    Dispute dispute = disputed(TODAY);
    resolve(dispute.id(), "accept", COMMENT).andExpect(status().isOk());
    jdbc.update("DELETE FROM notification");

    resolve(dispute.id(), "dismiss", COMMENT).andExpect(status().isConflict());

    assertThat(notifications(posterId)).isEmpty();
    assertThat(notifications(workerId)).isEmpty();
  }

  private record Dispute(long id, long scheduleId, long applicationId) {}

  private Dispute disputed(LocalDate workDate) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.disputed(jdbc, applicationId, workerId, posterId, workDate);
    long scheduleId = WorkScheduleFixture.idOf(jdbc, applicationId, workDate);
    long id =
        jdbc.queryForObject(
            "SELECT id FROM attendance_dispute WHERE schedule_id = ?", Long.class, scheduleId);
    return new Dispute(id, scheduleId, applicationId);
  }

  private void setCreatedAt(long disputeId, String createdAt) {
    jdbc.update("UPDATE attendance_dispute SET created_at = ? WHERE id = ?", createdAt, disputeId);
  }

  private String statusOf(long disputeId) {
    return jdbc.queryForObject(
        "SELECT status FROM attendance_dispute WHERE id = ?", String.class, disputeId);
  }

  private List<Map<String, Object>> notifications(long memberId) {
    return jdbc.queryForList(
        "SELECT type, message, application_id FROM notification WHERE member_id = ?", memberId);
  }

  private ResultActions resolve(long disputeId, String action, String comment) throws Exception {
    return resolveAs(admin, disputeId, action, comment);
  }

  private ResultActions resolveAs(
      MockHttpSession session, long disputeId, String action, String comment) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/attendance-disputes/{id}/{action}", disputeId, action))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"comment\":\"%s\"}".formatted(comment)));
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
