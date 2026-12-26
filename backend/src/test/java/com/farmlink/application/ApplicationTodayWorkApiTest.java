package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
class ApplicationTodayWorkApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final String ADDRESS = "경북 안동시";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private MockHttpSession poster;
  private MockHttpSession worker;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    poster = login("poster@farm.com");
    worker = login("worker@farm.com");
  }

  @Test
  @DisplayName("[APP-04] 오늘 근무가 있는 ACCEPTED 지원은 내 지원에 todaySchedule과 workAddress가 있고 확인 코드는 없다")
  void acceptedWorkTodayHasScheduleAndAddress() throws Exception {
    long applicationId = acceptedWork(TODAY, TODAY.plusDays(1));

    mine()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(applicationId))
        .andExpect(jsonPath("$.content[0].workAddress").value(ADDRESS))
        .andExpect(
            jsonPath("$.content[0].todaySchedule.id")
                .value(WorkScheduleFixture.idOf(jdbc, applicationId, TODAY)))
        .andExpect(jsonPath("$.content[0].todaySchedule.workDate").value(TODAY.toString()))
        .andExpect(jsonPath("$.content[0].todaySchedule.checkinAvailable").value(true))
        .andExpect(jsonPath("$.content[0].todaySchedule.checkinCode").value(nullValue()));
  }

  @Test
  @DisplayName("[APP-04] 오늘이 근무일이 아닌 ACCEPTED 지원은 workAddress만 있고 todaySchedule은 null이다")
  void acceptedWorkOnOtherDayHasOnlyAddress() throws Exception {
    acceptedWork(TODAY.plusDays(1));

    mine()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].workAddress").value(ADDRESS))
        .andExpect(jsonPath("$.content[0].todaySchedule").value(nullValue()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"APPLIED", "REJECTED", "CANCELED", "COMPLETED", "NO_SHOW"})
  @DisplayName("[APP-04] ACCEPTED가 아닌 지원은 오늘이 작업일이어도 todaySchedule과 workAddress가 모두 null이다")
  void otherStatusesHaveNeither(String status) throws Exception {
    long jobId = job(TODAY);
    long applicationId =
        ApplicationFixture.insertFinished(
            jdbc, jobId, workerId, status, LocalDateTime.of(2031, 4, 1, 11, 0));
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, TODAY, "POSTER");

    mine()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].status").value(status))
        .andExpect(jsonPath("$.content[0].todaySchedule").hasJsonPath())
        .andExpect(jsonPath("$.content[0].todaySchedule").value(nullValue()))
        .andExpect(jsonPath("$.content[0].workAddress").hasJsonPath())
        .andExpect(jsonPath("$.content[0].workAddress").value(nullValue()));
    view(applicationId, worker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workAddress").value(nullValue()));
  }

  @Test
  @DisplayName("[APP-04] ACCEPTED 지원의 workAddress는 작업자의 단건 조회에만 있고 구인자의 단건 조회와 지원자 목록에서는 null이다")
  void addressIsOnlyForWorker() throws Exception {
    long applicationId = acceptedWork(TODAY);
    long jobId =
        jdbc.queryForObject(
            "SELECT job_post_id FROM job_application WHERE id = ?", Long.class, applicationId);

    view(applicationId, worker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workAddress").value(ADDRESS));
    view(applicationId, poster)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workAddress").hasJsonPath())
        .andExpect(jsonPath("$.workAddress").value(nullValue()));
    mockMvc
        .perform(get("/api/jobs/{id}/applications", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(applicationId))
        .andExpect(jsonPath("$.content[0].workAddress").value(nullValue()))
        .andExpect(jsonPath("$.content[0].todaySchedule").value(nullValue()));
  }

  @Test
  @DisplayName("[APP-04] 오늘 근무에 이의를 냈으면 todaySchedule에 그 이의가 있고 다시 이의를 낼 수 없다")
  void todayScheduleHasDispute() throws Exception {
    long applicationId = ApplicationFixture.insert(jdbc, job(TODAY), workerId, "ACCEPTED");
    WorkScheduleFixture.disputed(jdbc, applicationId, workerId, posterId, TODAY);

    mine()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].todaySchedule.attendance").value("DISPUTED"))
        .andExpect(jsonPath("$.content[0].todaySchedule.dispute.status").value("RECEIVED"))
        .andExpect(jsonPath("$.content[0].todaySchedule.disputable").value(false));
  }

  @Test
  @DisplayName("[APP-04] 출근을 신고한 오늘 근무가 노쇼로 처리됐으면 todaySchedule의 disputable이 true다")
  void todayScheduleIsDisputable() throws Exception {
    long applicationId = ApplicationFixture.insert(jdbc, job(TODAY), workerId, "ACCEPTED");
    WorkScheduleFixture.reportedNoShow(jdbc, applicationId, workerId, TODAY, "SELF");

    mine()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].todaySchedule.disputable").value(true))
        .andExpect(jsonPath("$.content[0].todaySchedule.checkinAvailable").value(false));
  }

  @Test
  @DisplayName("[APP-04] 오늘 근무 조회는 나중에 수락된 지원이 한 쪽을 넘어도 오늘 근무의 지원 하나를 돌려준다")
  void todayWorkIsFoundBeyondFirstPage() throws Exception {
    long applicationId = acceptedWork(TODAY, TODAY.plusDays(1));
    jdbc.update(
        "UPDATE job_application SET applied_at = ? WHERE id = ?",
        LocalDateTime.of(2031, 3, 1, 9, 0),
        applicationId);
    for (int day = 2; day <= 21; day++) {
      long laterId = acceptedWork(TODAY.plusDays(day));
      jdbc.update(
          "UPDATE job_application SET applied_at = ? WHERE id = ?",
          LocalDateTime.of(2031, 3, 20, 9, 0),
          laterId);
    }

    mockMvc
        .perform(get("/api/applications/mine?status=ACCEPTED").session(worker))
        .andExpect(jsonPath("$.content[?(@.id == %d)]".formatted(applicationId)).isEmpty());
    today()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.application.id").value(applicationId))
        .andExpect(jsonPath("$.application.workDates.length()").value(2))
        .andExpect(jsonPath("$.application.workAddress").value(ADDRESS))
        .andExpect(jsonPath("$.application.poster.id").value(posterId))
        .andExpect(jsonPath("$.application.applicant").value(nullValue()))
        .andExpect(jsonPath("$.application.todaySchedule.workDate").value(TODAY.toString()))
        .andExpect(jsonPath("$.application.todaySchedule.checkinAvailable").value(true))
        .andExpect(jsonPath("$.application.todaySchedule.checkinCode").value(nullValue()));
  }

  @Test
  @DisplayName("[APP-04] 오늘 근무 조회는 오늘 근무가 없으면 application이 null이다")
  void todayWorkIsNullWithoutWorkToday() throws Exception {
    acceptedWork(TODAY.plusDays(1));

    today()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.application").hasJsonPath())
        .andExpect(jsonPath("$.application").value(nullValue()));
  }

  @Test
  @DisplayName("[APP-04] 오늘 근무 조회는 끝난 지원의 오늘 근무를 돌려주지 않는다")
  void todayWorkIsNullForFinishedApplication() throws Exception {
    long applicationId =
        ApplicationFixture.insertFinished(
            jdbc, job(TODAY), workerId, "COMPLETED", LocalDateTime.of(2031, 4, 1, 11, 0));
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, TODAY, "POSTER");

    today()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.application").hasJsonPath())
        .andExpect(jsonPath("$.application").value(nullValue()));
  }

  @Test
  @DisplayName("[APP-04] 오늘 근무 조회는 다른 작업자의 오늘 근무를 돌려주지 않는다")
  void todayWorkOfOthersIsHidden() throws Exception {
    acceptedWork(TODAY);

    mockMvc
        .perform(get("/api/applications/mine/today").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.application").hasJsonPath())
        .andExpect(jsonPath("$.application").value(nullValue()));
  }

  private long acceptedWork(LocalDate... workDates) {
    long applicationId = ApplicationFixture.insert(jdbc, job(workDates), workerId, "ACCEPTED");
    for (LocalDate workDate : workDates) {
      WorkScheduleFixture.pending(jdbc, applicationId, workerId, workDate);
    }
    return applicationId;
  }

  private long job(LocalDate... workDates) {
    return JobFixture.insert(
        jdbc, posterId, "CLOSED", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDates));
  }

  private ResultActions view(long applicationId, MockHttpSession session) throws Exception {
    return mockMvc.perform(get("/api/applications/{id}", applicationId).session(session));
  }

  private ResultActions mine() throws Exception {
    return mockMvc.perform(get("/api/applications/mine").session(worker));
  }

  private ResultActions today() throws Exception {
    return mockMvc.perform(get("/api/applications/mine/today").session(worker));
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
