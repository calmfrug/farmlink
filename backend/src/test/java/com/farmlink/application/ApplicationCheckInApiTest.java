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
class ApplicationCheckInApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final String CODE = WorkScheduleFixture.CODE;
  private static final String WRONG_CODE = "654321";
  private static final String FORMAT_MESSAGE = "현장 확인 코드는 숫자 6자리로 입력하세요.";
  private static final String MISMATCH_MESSAGE = "현장 확인 코드가 맞지 않습니다.";
  private static final String LIMIT_MESSAGE = "코드 입력 횟수를 넘었습니다. 코드 없이 출근을 신고하세요.";
  private static final String NOT_TODAY_MESSAGE = "근무 당일에만 출근을 신고할 수 있습니다.";
  private static final String CODE_CHECKED_MESSAGE = "작업자가 현장 확인 코드로 출근을 신고한 근무입니다.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private MockHttpSession worker;
  private MockHttpSession poster;
  private MockHttpSession stranger;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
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
      "[APP-04] (E-20) 오늘이 작업일인 PENDING 근무를 작업자가 code 없이 신고하면 200이고 checkinAt은 Clock 시각, checkinType SELF, attendance PENDING이다")
  void checkInWithoutCode() throws Exception {
    long scheduleId = pendingSchedule(TODAY);

    checkIn(scheduleId, worker, "{}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(scheduleId))
        .andExpect(jsonPath("$.checkinAt").value("2031-04-01T12:00:00+09:00"))
        .andExpect(jsonPath("$.checkinType").value("SELF"))
        .andExpect(jsonPath("$.attendance").value("PENDING"))
        .andExpect(jsonPath("$.checkinAvailable").value(false))
        .andExpect(jsonPath("$.codeInputAvailable").value(false));

    assertThat(
            jdbc.queryForObject(
                "SELECT checkin_at FROM work_schedule WHERE id = ?",
                LocalDateTime.class,
                scheduleId))
        .isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0, 0));
  }

  @Test
  @DisplayName("[APP-04] (E-20) 같은 근무를 맞는 code로 신고하면 200이고 checkinType CODE다")
  void checkInWithRightCode() throws Exception {
    long scheduleId = pendingSchedule(TODAY);

    checkIn(scheduleId, worker, code(CODE))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.checkinType").value("CODE"))
        .andExpect(jsonPath("$.checkinAt").value("2031-04-01T12:00:00+09:00"));

    assertThat(checkinTypeOf(scheduleId)).isEqualTo("CODE");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-20) 같은 근무를 틀린 code로 신고하면 400 INVALID_INPUT(field code)이고 DB의 checkin_fail_count가 1, checkinAt은 null이다")
  void wrongCodeCountsFailure() throws Exception {
    long scheduleId = pendingSchedule(TODAY);

    checkIn(scheduleId, worker, code(WRONG_CODE))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("code"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MISMATCH_MESSAGE));

    assertThat(failCountOf(scheduleId)).isEqualTo(1);
    assertThat(checkinTypeOf(scheduleId)).isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT checkin_at FROM work_schedule WHERE id = ?",
                LocalDateTime.class,
                scheduleId))
        .isNull();
  }

  @Test
  @DisplayName(
      "[APP-04] (E-20) 실패가 한도보다 1회 적은 근무를 틀린 code로 신고하면 400이고 실패가 5회다. 이어서 맞는 code는 409 INVALID_STATE이고 code 없는 신고는 200 SELF다")
  void failureLimitBoundary() throws Exception {
    long scheduleId = pendingSchedule(TODAY);
    jdbc.update("UPDATE work_schedule SET checkin_fail_count = 4 WHERE id = ?", scheduleId);

    checkIn(scheduleId, worker, code(WRONG_CODE))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("code"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MISMATCH_MESSAGE));
    assertThat(failCountOf(scheduleId)).isEqualTo(5);

    checkIn(scheduleId, worker, code(CODE))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(LIMIT_MESSAGE));
    assertThat(failCountOf(scheduleId)).isEqualTo(5);

    checkIn(scheduleId, worker, "{}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.checkinType").value("SELF"));
  }

  @Test
  @DisplayName(
      "[APP-04] (E-20) 다섯 자리 짧은 숫자, 일곱 자리 긴 숫자, 숫자가 아닌 값, 빈 문자열, 공백만 있는 값을 code로 신고하면 각각 400 INVALID_INPUT(field code)이고 실패 횟수가 늘지 않는다")
  void malformedCodeIsRejectedBeforeCounting() throws Exception {
    long scheduleId = pendingSchedule(TODAY);

    for (String malformed : List.of("12345", "abcdef", "", "      ", "1234567")) {
      checkIn(scheduleId, worker, code(malformed))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[0].field").value("code"))
          .andExpect(jsonPath("$.fieldErrors[0].message").value(FORMAT_MESSAGE));
    }

    assertThat(failCountOf(scheduleId)).isZero();
  }

  @Test
  @DisplayName("[APP-04] (E-20) 본문 {\"code\": null}로 신고하면 200이고 checkinType SELF다")
  void nullCodeIsSelf() throws Exception {
    long scheduleId = pendingSchedule(TODAY);

    checkIn(scheduleId, worker, "{\"code\": null}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.checkinType").value("SELF"));
  }

  @Test
  @DisplayName(
      "[APP-04] (E-20) 작업일이 내일인 근무와 어제인 근무를 신고하면 각각 409 INVALID_STATE이고 message가 근무 당일 문구다")
  void onlyOnWorkDate() throws Exception {
    long tomorrow = pendingSchedule(TODAY.plusDays(1));
    long yesterday = pendingSchedule(TODAY.minusDays(1));

    for (long scheduleId : List.of(tomorrow, yesterday)) {
      checkIn(scheduleId, worker, "{}")
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("INVALID_STATE"))
          .andExpect(jsonPath("$.message").value(NOT_TODAY_MESSAGE));
      assertThat(checkinTypeOf(scheduleId)).isNull();
    }
  }

  @Test
  @DisplayName("[APP-04] 그 공고의 구인자가 신고하면 403 FORBIDDEN이다")
  void posterIsForbidden() throws Exception {
    long scheduleId = pendingSchedule(TODAY);

    checkIn(scheduleId, poster, "{}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[APP-04] 다른 회원이 조회할 수 있는 공고의 근무를 신고하면 403 FORBIDDEN이다")
  void strangerIsForbidden() throws Exception {
    long scheduleId = pendingSchedule(TODAY);

    checkIn(scheduleId, stranger, "{}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(checkinTypeOf(scheduleId)).isNull();
  }

  @Test
  @DisplayName("[APP-04] 작성자가 정지된 공고의 근무를 다른 회원이 신고하면 404 NOT_FOUND다")
  void strangerOnSuspendedPosterJobIsNotFound() throws Exception {
    long scheduleId = pendingSchedule(TODAY);
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    checkIn(scheduleId, stranger, "{}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[APP-04] 작성자가 정지된 공고의 오늘 근무를 그 작업자가 신고하면 200이다")
  void workerOnSuspendedPosterJobIsOk() throws Exception {
    long scheduleId = pendingSchedule(TODAY);
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    checkIn(scheduleId, worker, "{}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.checkinType").value("SELF"));
  }

  @Test
  @DisplayName("[APP-04] ADMIN이 신고하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    long scheduleId = pendingSchedule(TODAY);

    checkIn(scheduleId, admin, "{}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[APP-04] 없는 근무 id를 신고하면 404 NOT_FOUND다")
  void unknownScheduleIsNotFound() throws Exception {
    checkIn(999_999L, worker, "{}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName(
      "[APP-04] (E-10) CODE로 신고한 오늘 근무를 구인자가 시작 시각 뒤 NO_SHOW로 체크하면 409 INVALID_STATE이고 CODE 문구다. ATTENDED 체크는 200이다")
  void noShowAfterCodeCheckInIsRejected() throws Exception {
    long scheduleId = pendingSchedule(TODAY);
    checkIn(scheduleId, worker, code(CODE)).andExpect(status().isOk());

    checkAttendance(scheduleId, "NO_SHOW")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(CODE_CHECKED_MESSAGE));
    assertThat(attendanceOf(scheduleId)).isEqualTo("PENDING");

    checkAttendance(scheduleId, "ATTENDED")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schedule.attendance").value("ATTENDED"));
  }

  @Test
  @DisplayName("[APP-04] (E-10) SELF로 신고한 오늘 근무를 구인자가 시작 시각 뒤 NO_SHOW로 체크하면 200이다")
  void noShowAfterSelfCheckInIsAccepted() throws Exception {
    long scheduleId = pendingSchedule(TODAY);
    checkIn(scheduleId, worker, "{}").andExpect(status().isOk());

    checkAttendance(scheduleId, "NO_SHOW")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schedule.attendance").value("NO_SHOW"));
  }

  @Test
  @DisplayName("[APP-04] 오늘 PENDING 근무를 구인자가 근무 목록으로 조회하면 checkinCode가 DB 값이고 작업자가 조회하면 null이다")
  void listShowsCodeOnlyToPoster() throws Exception {
    long applicationId = acceptedApplication(TODAY);
    jdbc.update(
        "UPDATE work_schedule SET checkin_code = '482910' WHERE application_id = ?", applicationId);

    mockMvc
        .perform(withToken(get("/api/applications/{id}/schedules", applicationId)).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].checkinCode").value("482910"))
        .andExpect(jsonPath("$[0].checkinAvailable").value(false))
        .andExpect(jsonPath("$[0].codeInputAvailable").value(false));

    mockMvc
        .perform(withToken(get("/api/applications/{id}/schedules", applicationId)).session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].checkinCode").isEmpty())
        .andExpect(jsonPath("$[0].checkinAvailable").value(true))
        .andExpect(jsonPath("$[0].codeInputAvailable").value(true));
  }

  private long pendingSchedule(LocalDate workDate) {
    long applicationId = acceptedApplication(workDate);
    return WorkScheduleFixture.idOf(jdbc, applicationId, workDate);
  }

  private long acceptedApplication(LocalDate workDate) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, workDate);
    return applicationId;
  }

  private static String code(String value) {
    return "{\"code\":\"%s\"}".formatted(value);
  }

  private ResultActions checkIn(long scheduleId, MockHttpSession session, String body)
      throws Exception {
    return mockMvc.perform(
        withToken(post("/api/schedules/{id}/check-in", scheduleId))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions checkAttendance(long scheduleId, String attendance) throws Exception {
    return mockMvc.perform(
        withToken(patch("/api/schedules/{id}/attendance", scheduleId))
            .session(poster)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"attendance\":\"%s\"}".formatted(attendance)));
  }

  private int failCountOf(long scheduleId) {
    return jdbc.queryForObject(
        "SELECT checkin_fail_count FROM work_schedule WHERE id = ?", Integer.class, scheduleId);
  }

  private String checkinTypeOf(long scheduleId) {
    return jdbc.queryForObject(
        "SELECT checkin_type FROM work_schedule WHERE id = ?", String.class, scheduleId);
  }

  private String attendanceOf(long scheduleId) {
    return jdbc.queryForObject(
        "SELECT attendance FROM work_schedule WHERE id = ?", String.class, scheduleId);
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
