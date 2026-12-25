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
class ApplicationNoShowTimeApiTest extends SpyBeansIntegrationTestBase {

  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final Instant AT_0759_59 = Instant.parse("2031-03-31T22:59:59Z");
  private static final Instant AT_0800_00 = Instant.parse("2031-03-31T23:00:00Z");
  private static final Instant AT_0700_00 = Instant.parse("2031-03-31T22:00:00Z");
  private static final String BEFORE_START = "근무 시작 시각부터 노쇼로 처리할 수 있습니다.";
  private static final String PAST_DEADLINE = "마지막 작업일 3일 뒤까지만 노쇼로 처리할 수 있습니다.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private int extraWorkers;
  private long posterId;
  private long workerId;
  private MockHttpSession worker;
  private MockHttpSession poster;

  @BeforeEach
  void setUp() throws Exception {
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    worker = login("worker@farm.com");
    poster = login("poster@farm.com");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-10) 시작 시각 08:00 근무를 07:59:59에 NO_SHOW로 체크하면 409 INVALID_STATE이고 PENDING 그대로다")
  void noShowBeforeStartIsInvalidState() throws Exception {
    doReturn(AT_0759_59).when(clock).instant();
    long scheduleId = pendingSchedule(TODAY);

    check(scheduleId, "NO_SHOW")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(BEFORE_START));

    assertThat(attendanceOf(scheduleId)).isEqualTo("PENDING");
  }

  @Test
  @DisplayName("[APP-04] (E-10) 시작 시각 08:00 근무를 08:00:00에 NO_SHOW로 체크하면 200이고 NO_SHOW다")
  void noShowAtStartIsAccepted() throws Exception {
    doReturn(AT_0800_00).when(clock).instant();
    long scheduleId = pendingSchedule(TODAY);

    check(scheduleId, "NO_SHOW")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schedule.attendance").value("NO_SHOW"));

    assertThat(attendanceOf(scheduleId)).isEqualTo("NO_SHOW");
  }

  @Test
  @DisplayName("[APP-04] (E-10) 시작 시각 전인 07:00에도 ATTENDED로 체크하면 200이다")
  void attendedBeforeStartIsAccepted() throws Exception {
    doReturn(AT_0700_00).when(clock).instant();
    long scheduleId = pendingSchedule(TODAY);

    check(scheduleId, "ATTENDED")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schedule.attendance").value("ATTENDED"));
  }

  @Test
  @DisplayName("[APP-04] (E-10) 작업일 2일 공고에서 마지막 작업일 + 3일이 오늘이면 첫날 근무를 NO_SHOW로 체크해도 200이다")
  void noShowOnDeadlineIsAccepted() throws Exception {
    doReturn(AT_0800_00).when(clock).instant();
    long firstDay = firstDayOfTwoDayJob(TODAY.minusDays(4));

    check(firstDay, "NO_SHOW")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schedule.attendance").value("NO_SHOW"));
  }

  @Test
  @DisplayName(
      "[APP-04] (E-10) 작업일 2일 공고에서 마지막 작업일 + 3일의 하루 뒤에는 첫날 근무 NO_SHOW가 409 INVALID_STATE이고 PENDING 그대로다")
  void noShowPastDeadlineIsInvalidState() throws Exception {
    doReturn(AT_0800_00.plusSeconds(24 * 3600)).when(clock).instant();
    long firstDay = firstDayOfTwoDayJob(TODAY.minusDays(4));

    check(firstDay, "NO_SHOW")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(PAST_DEADLINE));

    assertThat(attendanceOf(firstDay)).isEqualTo("PENDING");
  }

  @Test
  @DisplayName("[APP-04] (E-10) 작업일 2일 공고에서 마지막 작업일 + 3일의 하루 뒤에도 첫날 근무 ATTENDED는 200이다")
  void attendedPastDeadlineIsAccepted() throws Exception {
    doReturn(AT_0800_00.plusSeconds(24 * 3600)).when(clock).instant();
    long firstDay = firstDayOfTwoDayJob(TODAY.minusDays(4));

    check(firstDay, "ATTENDED")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schedule.attendance").value("ATTENDED"));
  }

  @Test
  @DisplayName("[APP-04] 시작 시각 08:00인 공고의 근무 2일을 작업자와 구인자가 조회하면 행마다 noShowFrom이 그 작업일 08:00이다")
  void listsNoShowFrom() throws Exception {
    doReturn(AT_0800_00).when(clock).instant();
    long applicationId = acceptedApplication(List.of(TODAY, TODAY.plusDays(1)), workerId);

    for (MockHttpSession session : List.of(worker, poster)) {
      mockMvc
          .perform(
              withToken(get("/api/applications/{id}/schedules", applicationId)).session(session))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$[0].noShowFrom").value("2031-04-01T08:00:00+09:00"))
          .andExpect(jsonPath("$[1].noShowFrom").value("2031-04-02T08:00:00+09:00"));
    }
  }

  @Test
  @DisplayName("[APP-04] NO_SHOW 체크 응답의 schedule.noShowFrom이 목록 조회의 값과 같다")
  void resultNoShowFromMatchesList() throws Exception {
    doReturn(AT_0800_00).when(clock).instant();
    long applicationId = acceptedApplication(List.of(TODAY, TODAY.plusDays(1)), workerId);
    long scheduleId = WorkScheduleFixture.idOf(jdbc, applicationId, TODAY);

    check(scheduleId, "NO_SHOW")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schedule.noShowFrom").value("2031-04-01T08:00:00+09:00"));

    mockMvc
        .perform(withToken(get("/api/applications/{id}/schedules", applicationId)).session(poster))
        .andExpect(jsonPath("$[0].noShowFrom").value("2031-04-01T08:00:00+09:00"));
  }

  private long firstDayOfTwoDayJob(LocalDate firstWorkDate) {
    long otherWorker =
        MemberFixture.insert(jdbc, encoder, "w" + (++extraWorkers) + "@farm.com", "USER", "ACTIVE");
    long applicationId =
        acceptedApplication(List.of(firstWorkDate, firstWorkDate.plusDays(1)), otherWorker);
    return WorkScheduleFixture.idOf(jdbc, applicationId, firstWorkDate);
  }

  private long pendingSchedule(LocalDate workDate) {
    long otherWorker =
        MemberFixture.insert(jdbc, encoder, "w" + (++extraWorkers) + "@farm.com", "USER", "ACTIVE");
    long applicationId = acceptedApplication(List.of(workDate), otherWorker);
    return WorkScheduleFixture.idOf(jdbc, applicationId, workDate);
  }

  private long acceptedApplication(List<LocalDate> workDates, long applicantId) {
    long jobId =
        JobFixture.insert(jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), workDates);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, applicantId, "ACCEPTED");
    for (LocalDate workDate : workDates) {
      WorkScheduleFixture.pending(jdbc, applicationId, applicantId, workDate);
    }
    return applicationId;
  }

  private String attendanceOf(long scheduleId) {
    return jdbc.queryForObject(
        "SELECT attendance FROM work_schedule WHERE id = ?", String.class, scheduleId);
  }

  private ResultActions check(long scheduleId, String attendance) throws Exception {
    return mockMvc.perform(
        withToken(patch("/api/schedules/{id}/attendance", scheduleId))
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
