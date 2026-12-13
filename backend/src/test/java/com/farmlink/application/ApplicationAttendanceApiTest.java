package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
class ApplicationAttendanceApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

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
  @DisplayName("[APP-04] (E-10) 작업일이 내일인 근무를 체크하면 409 INVALID_STATE이고 근무는 PENDING 그대로다")
  void tomorrowIsInvalidState() throws Exception {
    long applicationId = accepted("OPEN", today.plusDays(1));
    long scheduleId = scheduleOf(applicationId, today.plusDays(1));

    check(scheduleId, poster, "ATTENDED")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value("작업일 당일부터 출근을 처리할 수 있어요."));

    assertThat(attendanceOf(scheduleId)).isEqualTo("PENDING");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-10) 작업일이 오늘인 근무를 ATTENDED로 체크하면 200, attendance ATTENDED, checkedBy POSTER, checkedAt 기록")
  void todayIsChecked() throws Exception {
    long applicationId = accepted("OPEN", today);
    long scheduleId = scheduleOf(applicationId, today);

    check(scheduleId, poster, "ATTENDED")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schedule.id").value(scheduleId))
        .andExpect(jsonPath("$.schedule.attendance").value("ATTENDED"))
        .andExpect(jsonPath("$.schedule.checkedBy").value("POSTER"))
        .andExpect(jsonPath("$.schedule.checkedAt").value("2031-04-01T12:00:00+09:00"))
        .andExpect(jsonPath("$.applicationStatus").value("COMPLETED"));

    assertThat(attendanceOf(scheduleId)).isEqualTo("ATTENDED");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-10) 근무 3일 중 2일 처리 뒤 마지막 날 ATTENDED면 COMPLETED, finished_at 기록, 응답 settlementId가 만들어진 정산 id다")
  void lastDayCompletes() throws Exception {
    long applicationId = acceptedPending("OPEN", today);
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, today.minusDays(2), "POSTER");
    WorkScheduleFixture.noShow(jdbc, applicationId, workerId, today.minusDays(1));
    long scheduleId = scheduleOf(applicationId, today);

    check(scheduleId, poster, "ATTENDED")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicationStatus").value("COMPLETED"))
        .andExpect(
            jsonPath("$.settlementId")
                .value(
                    jdbc.queryForObject(
                        "SELECT id FROM settlement WHERE application_id = ?",
                        Long.class,
                        applicationId)));

    assertThat(statusOf(applicationId)).isEqualTo("COMPLETED");
    assertThat(finishedAtOf(applicationId)).isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0));
  }

  @Test
  @DisplayName("[APP-04] (E-10) 근무 2일 중 1일 NO_SHOW 뒤 남은 날도 NO_SHOW면 지원은 NO_SHOW, finished_at 기록")
  void allNoShow() throws Exception {
    long applicationId = acceptedPending("OPEN", today);
    WorkScheduleFixture.noShow(jdbc, applicationId, workerId, today.minusDays(1));
    long scheduleId = scheduleOf(applicationId, today);

    check(scheduleId, poster, "NO_SHOW")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schedule.attendance").value("NO_SHOW"))
        .andExpect(jsonPath("$.applicationStatus").value("NO_SHOW"));

    assertThat(statusOf(applicationId)).isEqualTo("NO_SHOW");
    assertThat(finishedAtOf(applicationId)).isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0));
  }

  @Test
  @DisplayName("[APP-04] attendance 값이 PENDING이면 400 INVALID_INPUT이고 근무는 그대로다")
  void pendingValueIsInvalid() throws Exception {
    long applicationId = accepted("OPEN", today);
    long scheduleId = scheduleOf(applicationId, today);

    check(scheduleId, poster, "PENDING")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors").isEmpty());

    assertThat(attendanceOf(scheduleId)).isEqualTo("PENDING");
  }

  @Test
  @DisplayName("[APP-04] attendance가 없으면 400 INVALID_INPUT이고 field는 attendance다")
  void missingValueIsInvalid() throws Exception {
    long applicationId = accepted("OPEN", today);
    long scheduleId = scheduleOf(applicationId, today);

    mockMvc
        .perform(
            withToken(patch("/api/schedules/{id}/attendance", scheduleId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("attendance"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("필수 항목이에요. 값을 입력하거나 골라 주세요."));
  }

  @Test
  @DisplayName("[APP-04] 다른 회원의 OPEN·CLOSED 공고의 근무를 체크하면 403 FORBIDDEN이다")
  void strangerIsForbidden() throws Exception {
    for (String jobStatus : List.of("OPEN", "CLOSED")) {
      long applicationId = accepted(jobStatus, today);
      long scheduleId = scheduleOf(applicationId, today);

      check(scheduleId, stranger, "ATTENDED")
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("FORBIDDEN"));

      assertThat(attendanceOf(scheduleId)).isEqualTo("PENDING");
      jdbc.update("DELETE FROM work_schedule WHERE id = ?", scheduleId);
    }
  }

  @Test
  @DisplayName("[APP-04] (D12) 작성자가 SUSPENDED인 공고의 근무를 다른 회원이 체크하면 404 NOT_FOUND다")
  void suspendedPosterIsNotFound() throws Exception {
    long applicationId = accepted("OPEN", today);
    long scheduleId = scheduleOf(applicationId, today);
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    check(scheduleId, stranger, "ATTENDED")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[APP-04] 작업자 본인이 자기 근무를 체크하면 403 FORBIDDEN이고 근무는 그대로다")
  void workerIsForbidden() throws Exception {
    long applicationId = accepted("OPEN", today);
    long scheduleId = scheduleOf(applicationId, today);

    check(scheduleId, worker, "ATTENDED")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(attendanceOf(scheduleId)).isEqualTo("PENDING");
  }

  @Test
  @DisplayName("[APP-04] ADMIN이 체크하면 403 FORBIDDEN이고 근무는 그대로다")
  void adminIsForbidden() throws Exception {
    long applicationId = accepted("OPEN", today);
    long scheduleId = scheduleOf(applicationId, today);

    check(scheduleId, admin, "ATTENDED")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(attendanceOf(scheduleId)).isEqualTo("PENDING");
  }

  @Test
  @DisplayName("[APP-04] 없는 근무 id를 체크하면 404 NOT_FOUND다 (판정 1)")
  void unknownScheduleIsNotFound() throws Exception {
    check(999_999L, poster, "ATTENDED")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[APP-04] 다른 회원 OPEN 공고의 작업일이 내일인 근무를 체크하면 403 FORBIDDEN이다 (판정 2가 6보다 먼저)")
  void permissionBeforeDate() throws Exception {
    long applicationId = accepted("OPEN", today.plusDays(1));
    long scheduleId = scheduleOf(applicationId, today.plusDays(1));

    check(scheduleId, stranger, "ATTENDED")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[APP-04] ACCEPTED 지원의 근무 목록을 작업자와 구인자가 조회하면 200이고 작업일 오름차순이다")
  void listsAscending() throws Exception {
    long applicationId = acceptedPending("OPEN", today.plusDays(2));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today.plusDays(1));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today.plusDays(3));

    for (MockHttpSession session : List.of(worker, poster)) {
      mockMvc
          .perform(
              withToken(get("/api/applications/{id}/schedules", applicationId)).session(session))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.length()").value(3))
          .andExpect(jsonPath("$[0].workDate").value(today.plusDays(1).toString()))
          .andExpect(jsonPath("$[1].workDate").value(today.plusDays(2).toString()))
          .andExpect(jsonPath("$[2].workDate").value(today.plusDays(3).toString()))
          .andExpect(jsonPath("$[0].attendance").value("PENDING"))
          .andExpect(jsonPath("$[0].applicationId").value(applicationId));
    }
  }

  @Test
  @DisplayName("[APP-04] 당사자가 아닌 USER가 근무 목록을 조회하면 403 FORBIDDEN이다")
  void listByStrangerIsForbidden() throws Exception {
    long applicationId = accepted("OPEN", today);

    mockMvc
        .perform(
            withToken(get("/api/applications/{id}/schedules", applicationId)).session(stranger))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  private long accepted(String jobStatus, LocalDate workDate) {
    return acceptedPending(jobStatus, workDate);
  }

  private long acceptedPending(String jobStatus, LocalDate workDate) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, jobStatus, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, workDate);
    return applicationId;
  }

  private long scheduleOf(long applicationId, LocalDate workDate) {
    return WorkScheduleFixture.idOf(jdbc, applicationId, workDate);
  }

  private String attendanceOf(long scheduleId) {
    return jdbc.queryForObject(
        "SELECT attendance FROM work_schedule WHERE id = ?", String.class, scheduleId);
  }

  private String statusOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private LocalDateTime finishedAtOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT finished_at FROM job_application WHERE id = ?", LocalDateTime.class, applicationId);
  }

  private ResultActions check(long scheduleId, MockHttpSession session, String attendance)
      throws Exception {
    return mockMvc.perform(
        withToken(patch("/api/schedules/{id}/attendance", scheduleId))
            .session(session)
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
