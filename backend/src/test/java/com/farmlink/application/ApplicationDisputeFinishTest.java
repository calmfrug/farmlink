package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.application.dto.AttendanceChoice;
import com.farmlink.application.dto.AttendanceRequest;
import com.farmlink.application.dto.AttendanceResult;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicationDisputeFinishTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDate YESTERDAY = TODAY.minusDays(1);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private MockHttpSession poster;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    poster = login("poster@farm.com");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-10) 근무 2일 중 1일 ATTENDED일 때 출근을 신고한 남은 날을 NO_SHOW로 처리하면 ACCEPTED이고 settlementId와 finished_at이 null이다")
  void reportedNoShowKeepsApplicationAccepted() throws Exception {
    long applicationId = acceptedApplication(List.of(YESTERDAY, TODAY));
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, YESTERDAY, "POSTER");
    WorkScheduleFixture.reportedPending(jdbc, applicationId, workerId, TODAY, "SELF");

    noShow(WorkScheduleFixture.idOf(jdbc, applicationId, TODAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicationStatus").value("ACCEPTED"))
        .andExpect(jsonPath("$.settlementId").value(org.hamcrest.Matchers.nullValue()))
        .andExpect(jsonPath("$.schedule.disputable").value(false));

    assertThat(
            jdbc.queryForMap(
                "SELECT status, finished_at FROM job_application WHERE id = ?", applicationId))
        .containsEntry("status", "ACCEPTED")
        .containsEntry("finished_at", null);
    assertThat(settlementCount(applicationId)).isZero();
  }

  @ParameterizedTest
  @CsvSource({"3, ACCEPTED", "4, COMPLETED"})
  @DisplayName(
      "[APP-04] (E-10) 신고한 노쇼를 3일 전에 처리했으면 오늘 남은 근무를 출근 처리해도 ACCEPTED고, 4일 전에 처리했으면 COMPLETED다")
  void finishesWhenDisputeDeadlinePassed(int checkedDaysAgo, String expected) throws Exception {
    LocalDate noShowDate = TODAY.minusDays(5);
    long applicationId = acceptedApplication(List.of(noShowDate, TODAY));
    WorkScheduleFixture.reportedNoShow(
        jdbc,
        applicationId,
        workerId,
        noShowDate,
        "SELF",
        TODAY.minusDays(checkedDaysAgo).atTime(9, 0));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, TODAY);

    check(WorkScheduleFixture.idOf(jdbc, applicationId, TODAY), "ATTENDED")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicationStatus").value(expected));

    assertThat(settlementCount(applicationId)).isEqualTo(expected.equals("COMPLETED") ? 1 : 0);
  }

  @Test
  @DisplayName(
      "[APP-04] (E-10) 근무 2일 중 1일 ATTENDED일 때 신고하지 않은 남은 날을 NO_SHOW로 처리하면 COMPLETED이고 정산 work_days가 1이다")
  void unreportedNoShowCompletes() {
    long applicationId = acceptedApplication(List.of(YESTERDAY, TODAY));
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, YESTERDAY, "POSTER");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, TODAY);

    AttendanceResult result =
        applicationService.checkAttendance(
            WorkScheduleFixture.idOf(jdbc, applicationId, TODAY),
            posterId,
            new AttendanceRequest(AttendanceChoice.NO_SHOW));

    assertThat(result.applicationStatus())
        .isEqualTo(AttendanceResult.AttendanceApplicationStatus.COMPLETED);
    assertThat(
            jdbc.queryForObject(
                "SELECT work_days FROM settlement WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[APP-04] (E-10) 근무 1일을 신고하지 않은 채 NO_SHOW로 처리하면 지원이 NO_SHOW로 끝나고 정산이 없다")
  void unreportedSingleDayNoShowEndsApplication() {
    long applicationId = acceptedApplication(List.of(TODAY));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, TODAY);

    AttendanceResult result =
        applicationService.checkAttendance(
            WorkScheduleFixture.idOf(jdbc, applicationId, TODAY),
            posterId,
            new AttendanceRequest(AttendanceChoice.NO_SHOW));

    assertThat(result.applicationStatus())
        .isEqualTo(AttendanceResult.AttendanceApplicationStatus.NO_SHOW);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo("NO_SHOW");
    assertThat(settlementCount(applicationId)).isZero();
  }

  @Test
  @DisplayName(
      "[NOT-02] (E-19) 구인자가 오늘 근무를 NO_SHOW로 처리하면 작업자에게 ATTENDANCE_NO_SHOW가 한 건 생기고 message에 공고 제목과 M/d 근무일이 있다. ATTENDED 처리는 알림이 없다")
  void noShowNotifiesWorker() throws Exception {
    long noShowApplication = acceptedApplication(List.of(TODAY));
    WorkScheduleFixture.pending(jdbc, noShowApplication, workerId, TODAY);
    long otherWorker = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    long attendedApplication = acceptedApplication(List.of(TODAY), otherWorker);
    WorkScheduleFixture.pending(jdbc, attendedApplication, otherWorker, TODAY);

    check(WorkScheduleFixture.idOf(jdbc, attendedApplication, TODAY), "ATTENDED")
        .andExpect(status().isOk());

    assertThat(notifications(otherWorker)).isEmpty();

    check(WorkScheduleFixture.idOf(jdbc, noShowApplication, TODAY), "NO_SHOW")
        .andExpect(status().isOk());

    assertThat(notifications(workerId))
        .singleElement()
        .satisfies(n -> {
          assertThat(n).containsEntry("type", "ATTENDANCE_NO_SHOW");
          assertThat(n.get("message").toString()).contains("사과 수확 일손").contains("4/1");
          assertThat(n).containsEntry("application_id", noShowApplication);
        });
    assertThat(notifications(posterId)).isEmpty();
  }

  private long acceptedApplication(List<LocalDate> workDates) {
    return acceptedApplication(workDates, workerId);
  }

  private long acceptedApplication(List<LocalDate> workDates, long applicantId) {
    long jobId =
        JobFixture.insert(jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), workDates);
    return ApplicationFixture.insert(jdbc, jobId, applicantId, "ACCEPTED");
  }

  private int settlementCount(long applicationId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM settlement WHERE application_id = ?", Integer.class, applicationId);
  }

  private List<Map<String, Object>> notifications(long memberId) {
    return jdbc.queryForList(
        "SELECT type, message, application_id FROM notification WHERE member_id = ?", memberId);
  }

  private ResultActions noShow(long scheduleId) throws Exception {
    return check(scheduleId, "NO_SHOW");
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
