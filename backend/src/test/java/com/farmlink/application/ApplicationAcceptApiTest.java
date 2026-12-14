package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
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
class ApplicationAcceptApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private LocalDate today;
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
    poster = login("poster@farm.com");
    stranger = login("stranger@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName(
      "[APP-02] 정원 3, 수락 0인 OPEN 공고의 APPLIED 지원을 수락하면 200 ACCEPTED, decidedAt·acceptedAt 기록, accepted_count 1, 공고 OPEN")
  void acceptsApplied() throws Exception {
    long jobId = job("OPEN", 3, 0, List.of(today.plusDays(3)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    accept(applicationId, poster)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.decidedAt").isNotEmpty())
        .andExpect(jsonPath("$.acceptedAt").isNotEmpty())
        .andExpect(jsonPath("$.applicant.id").value(workerId))
        .andExpect(jsonPath("$.job.status").value("OPEN"));

    assertThat(statusOf(applicationId)).isEqualTo("ACCEPTED");
    assertThat(
            jdbc.queryForObject(
                "SELECT accepted_at FROM job_application WHERE id = ?",
                LocalDateTime.class,
                applicationId))
        .isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0, 0));
    assertThat(
            jdbc.queryForObject(
                "SELECT decided_at FROM job_application WHERE id = ?",
                LocalDateTime.class,
                applicationId))
        .isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0, 0));
    assertThat(acceptedCount(jobId)).isEqualTo(1);
    assertThat(jobStatus(jobId)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[APP-02] 작업일 3개 공고를 수락하면 work_schedule에 3행이 PENDING이고 worker_id는 작업자다")
  void createsSchedules() throws Exception {
    List<LocalDate> dates = List.of(today.plusDays(7), today.plusDays(3), today.plusDays(5));
    long jobId = job("OPEN", 3, 0, dates);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    accept(applicationId, poster).andExpect(status().isOk());

    List<String> rows =
        jdbc.query(
            "SELECT work_date, attendance, worker_id FROM work_schedule WHERE application_id = ?"
                + " ORDER BY id",
            (rs, i) ->
                rs.getString("work_date")
                    + " "
                    + rs.getString("attendance")
                    + " "
                    + rs.getLong("worker_id"),
            applicationId);
    assertThat(rows)
        .containsExactly(
            today.plusDays(3) + " PENDING " + workerId,
            today.plusDays(5) + " PENDING " + workerId,
            today.plusDays(7) + " PENDING " + workerId);
  }

  @Test
  @DisplayName("[APP-02] 정원 2, 수락 1인 공고를 수락하면 accepted_count 2이고 공고가 CLOSED가 된다")
  void closesWhenFull() throws Exception {
    long jobId = job("OPEN", 2, 1, List.of(today.plusDays(3)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    accept(applicationId, poster)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.job.status").value("CLOSED"));

    assertThat(acceptedCount(jobId)).isEqualTo(2);
    assertThat(jobStatus(jobId)).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName("[APP-02] 정원이 차서 CLOSED인 공고의 다른 APPLIED 지원을 수락하면 409 HEADCOUNT_FULL이다")
  void headcountFull() throws Exception {
    long jobId = job("CLOSED", 2, 2, List.of(today.plusDays(3)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    accept(applicationId, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("HEADCOUNT_FULL"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
    assertThat(acceptedCount(jobId)).isEqualTo(2);
  }

  @Test
  @DisplayName("[APP-02] 첫 작업일이 오늘인 OPEN 공고를 수락하면 409 INVALID_STATE다 (D1)")
  void firstWorkDateToday() throws Exception {
    long jobId = job("OPEN", 3, 0, List.of(today));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    accept(applicationId, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
    assertThat(acceptedCount(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-02] 다른 회원의 OPEN 공고에 온 지원을 수락하면 403 FORBIDDEN이다")
  void strangerIsForbidden() throws Exception {
    long applicationId = applied();

    accept(applicationId, stranger)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-02] 작성자가 SUSPENDED인 공고의 지원을 다른 회원이 수락하면 404 NOT_FOUND다 (D12)")
  void strangerOfHiddenJobIsNotFound() throws Exception {
    long applicationId = applied();
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    accept(applicationId, stranger)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-02] ADMIN이 수락을 호출하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    long applicationId = applied();

    accept(applicationId, admin)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[APP-02] 없는 지원 id를 수락하면 404 NOT_FOUND다")
  void unknownApplicationIsNotFound() throws Exception {
    accept(999_999L, poster)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName(
      "[APP-03] 작업자에게 D+5 수락 근무가 있을 때 D+5를 포함한 다른 공고를 수락하면 409 SCHEDULE_CONFLICT이고 지원은 APPLIED, accepted_count·work_schedule 행 수는 그대로다")
  void scheduleConflict() throws Exception {
    long firstJob = job("OPEN", 3, 1, List.of(today.plusDays(5)));
    long firstApplication = ApplicationFixture.insert(jdbc, firstJob, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, firstApplication, workerId, today.plusDays(5));
    long jobId = job("OPEN", 3, 0, List.of(today.plusDays(4), today.plusDays(5)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    accept(applicationId, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
    assertThat(acceptedCount(jobId)).isZero();
    assertThat(scheduleCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("[APP-03] 겹치는 날이 없는 두 공고의 같은 작업자 지원을 차례로 수락하면 둘 다 200 ACCEPTED다")
  void disjointJobsBothAccepted() throws Exception {
    long first =
        ApplicationFixture.insert(
            jdbc, job("OPEN", 3, 0, List.of(today.plusDays(3))), workerId, "APPLIED");
    long second =
        ApplicationFixture.insert(
            jdbc, job("OPEN", 3, 0, List.of(today.plusDays(4))), workerId, "APPLIED");

    accept(first, poster)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));
    accept(second, poster)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));

    assertThat(scheduleCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("[APP-03] 작업자의 근무가 D+5에 있고 그 작업자가 D+5 작업일 공고의 구인자여도 다른 작업자를 수락하면 200 ACCEPTED다")
  void posterOwnScheduleDoesNotBlock() throws Exception {
    long strangerId =
        jdbc.queryForObject("SELECT id FROM member WHERE email = 'stranger@farm.com'", Long.class);
    long otherJob =
        JobFixture.insert(
            jdbc,
            strangerId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(today.plusDays(5)));
    long otherApplication = ApplicationFixture.insert(jdbc, otherJob, posterId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, otherApplication, posterId, today.plusDays(5));
    long ownJob = job("OPEN", 3, 0, List.of(today.plusDays(5)));
    long applicationId = ApplicationFixture.insert(jdbc, ownJob, workerId, "APPLIED");

    accept(applicationId, poster)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE work_date = ?",
                Integer.class,
                today.plusDays(5)))
        .isEqualTo(2);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE work_date = ? AND worker_id IN (?, ?)",
                Integer.class,
                today.plusDays(5),
                posterId,
                workerId))
        .isEqualTo(2);
  }

  @Test
  @DisplayName(
      "[APP-02] (E-27) 모집 1인 공고에서 전체 날짜 지원 A를 수락한 뒤 첫날만 고른 지원 B를 수락하면 B는 409 HEADCOUNT_FULL이고 APPLIED이며 날짜별 수락 인원은 그대로다")
  void secondApplicationOnFullDateIsHeadcountFull() throws Exception {
    List<LocalDate> dates = List.of(today.plusDays(3), today.plusDays(4), today.plusDays(5));
    long jobId = job("OPEN", 1, 0, dates);
    long other = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    long all = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", dates);
    long first = ApplicationFixture.insert(jdbc, jobId, other, "APPLIED", List.of(dates.get(0)));

    accept(all, poster).andExpect(status().isOk());
    accept(first, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("HEADCOUNT_FULL"));

    assertThat(statusOf(first)).isEqualTo("APPLIED");
    assertThat(acceptedCounts(jobId)).containsExactly(1, 1, 1);
  }

  @Test
  @DisplayName(
      "[APP-02] (E-27) 첫날이 가득 찬 OPEN 공고에서 둘째 날만 고른 지원을 수락하면 200 ACCEPTED이고 둘째 날 수락 인원만 1 늘며 work_schedule은 둘째 날 한 행이다")
  void acceptsApplicationOnVacantDateOnly() throws Exception {
    List<LocalDate> dates = List.of(today.plusDays(3), today.plusDays(4), today.plusDays(5));
    long jobId = job("OPEN", 1, 0, dates);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ? AND work_date = ?",
        jobId,
        dates.get(0));
    long applicationId =
        ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", List.of(dates.get(1)));

    accept(applicationId, poster)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.workDates").value(contains(dates.get(1).toString())));

    assertThat(acceptedCounts(jobId)).containsExactly(1, 1, 0);
    assertThat(
            jdbc.queryForList(
                "SELECT work_date FROM work_schedule WHERE application_id = ?",
                String.class,
                applicationId))
        .containsExactly(dates.get(1).toString());
    assertThat(jobStatus(jobId)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[APP-02] (E-27) 마지막 빈 날짜를 채우는 수락은 공고를 CLOSED로 바꾸고 remainingHeadcount가 0이다")
  void fillingLastVacantDateClosesJob() throws Exception {
    List<LocalDate> dates = List.of(today.plusDays(3), today.plusDays(4));
    long jobId = job("OPEN", 2, 0, dates);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 2 WHERE job_post_id = ? AND work_date = ?",
        jobId,
        dates.get(0));
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ? AND work_date = ?",
        jobId,
        dates.get(1));
    long applicationId =
        ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", List.of(dates.get(1)));

    accept(applicationId, poster).andExpect(status().isOk());

    assertThat(jobStatus(jobId)).isEqualTo("CLOSED");
    mockMvc
        .perform(get("/api/jobs/{id}", jobId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.remainingHeadcount").value(0));
  }

  @Test
  @DisplayName("[APP-02] (E-27) 한 날짜만 가득 찬 공고는 OPEN이고 remainingHeadcount는 다른 날짜의 남은 인원 중 최댓값이다")
  void oneFullDateKeepsJobOpen() throws Exception {
    List<LocalDate> dates = List.of(today.plusDays(3), today.plusDays(4), today.plusDays(5));
    long jobId = job("OPEN", 3, 0, dates);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        jobId,
        dates.get(0));
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ? AND work_date = ?",
        jobId,
        dates.get(1));
    long applicationId =
        ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", List.of(dates.get(2)));

    accept(applicationId, poster).andExpect(status().isOk());

    assertThat(jobStatus(jobId)).isEqualTo("OPEN");
    mockMvc
        .perform(get("/api/jobs/{id}", jobId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.remainingHeadcount").value(2));
  }

  @Test
  @DisplayName("[APP-02] 모든 날짜가 차서 CLOSED인 공고의 APPLIED 지원을 수락하면 409 HEADCOUNT_FULL이다")
  void allDatesFullClosedJobIsHeadcountFull() throws Exception {
    List<LocalDate> dates = List.of(today.plusDays(3), today.plusDays(4));
    long jobId = job("CLOSED", 1, 1, dates);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", dates);

    accept(applicationId, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("HEADCOUNT_FULL"));

    assertThat(statusOf(applicationId)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName(
      "[APP-03] 작업자가 D+5 근무를 다른 공고에서 수락받은 상태에서 D+5를 고른 지원은 409 SCHEDULE_CONFLICT이고 D+6만 고른 지원은 수락된다")
  void conflictOnlyOnChosenDates() throws Exception {
    long firstJob = job("OPEN", 3, 1, List.of(today.plusDays(5)));
    long firstApplication = ApplicationFixture.insert(jdbc, firstJob, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, firstApplication, workerId, today.plusDays(5));
    List<LocalDate> dates = List.of(today.plusDays(5), today.plusDays(6));
    long jobId = job("OPEN", 3, 0, dates);
    long other = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    long conflicting =
        ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", List.of(dates.get(0)));
    long free = ApplicationFixture.insert(jdbc, jobId, other, "APPLIED", List.of(dates.get(1)));

    accept(conflicting, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));

    assertThat(acceptedCounts(jobId)).containsExactly(0, 0);
    assertThat(scheduleCount()).isEqualTo(1);
    assertThat(statusOf(conflicting)).isEqualTo("APPLIED");
    accept(free, poster).andExpect(status().isOk());
    assertThat(acceptedCounts(jobId)).containsExactly(0, 1);
  }

  @Test
  @DisplayName("[APP-03] 작업일 3일 공고에서 2일을 고른 지원을 수락하면 고른 2일만 PENDING 근무가 생기고 근무마다 checkin_code가 있다")
  void createsSchedulesForChosenDatesOnly() throws Exception {
    List<LocalDate> dates = List.of(today.plusDays(3), today.plusDays(4), today.plusDays(5));
    long jobId = job("OPEN", 3, 0, dates);
    long applicationId =
        ApplicationFixture.insert(
            jdbc, jobId, workerId, "APPLIED", List.of(dates.get(0), dates.get(2)));

    accept(applicationId, poster).andExpect(status().isOk());

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT work_date, attendance, checkin_code FROM work_schedule WHERE application_id ="
                + " ? ORDER BY work_date",
            applicationId);
    assertThat(rows).hasSize(2);
    assertThat(rows.get(0).get("work_date").toString()).isEqualTo(dates.get(0).toString());
    assertThat(rows.get(1).get("work_date").toString()).isEqualTo(dates.get(2).toString());
    assertThat(rows)
        .allSatisfy(row -> {
          assertThat(row.get("attendance")).isEqualTo("PENDING");
          assertThat(row.get("checkin_code").toString()).hasSize(6);
        });
  }

  private List<Integer> acceptedCounts(long jobId) {
    return jdbc.queryForList(
        "SELECT accepted_count FROM job_post_date WHERE job_post_id = ? ORDER BY work_date",
        Integer.class,
        jobId);
  }

  private int scheduleCount() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM work_schedule", Integer.class);
  }

  private long applied() {
    long jobId = job("OPEN", 3, 0, List.of(today.plusDays(3)));
    return ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
  }

  private long job(String status, int headcount, int accepted, List<LocalDate> dates) {
    long jobId =
        JobFixture.insert(jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), dates);
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, jobId);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ?", accepted, jobId);
    return jobId;
  }

  private int acceptedCount(long jobId) {
    return jdbc.queryForObject(
        "SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?",
        Integer.class,
        jobId);
  }

  private String jobStatus(long jobId) {
    return jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId);
  }

  private String statusOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private ResultActions accept(long applicationId, MockHttpSession session) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/applications/{id}/accept", applicationId)).session(session));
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
