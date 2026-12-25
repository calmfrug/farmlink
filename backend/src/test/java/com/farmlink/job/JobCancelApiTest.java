package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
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
class JobCancelApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String REASON = "비가 와서 취소합니다.";
  private static final String BODY = "{\"reason\":\"%s\"}".formatted(REASON);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private long worker2Id;
  private long worker3Id;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession other;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    worker2Id = MemberFixture.insert(jdbc, encoder, "worker2@farm.com", "USER", "ACTIVE");
    worker3Id = MemberFixture.insert(jdbc, encoder, "worker3@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("poster@farm.com");
    other = login("other@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName(
      "[JOB-05] APPLIED 2건, ACCEPTED 1건이 있는 OPEN 공고를 사유와 함께 취소하면 200 CANCELED이고 세 지원이 CANCELED(POSTER)이며 cancel_reason이 공고 사유와 같다")
  void cancelsAllApplications() throws Exception {
    long jobId = job("OPEN", 1, today.plusDays(2), today.plusDays(3));
    long applied1 = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    long applied2 = ApplicationFixture.insert(jdbc, jobId, worker2Id, "APPLIED");
    long accepted = accepted(jobId, worker3Id, today.plusDays(2), today.plusDays(3));
    long otherJob = job("OPEN", 1, today.plusDays(2), today.plusDays(3));
    long otherApplied = ApplicationFixture.insert(jdbc, otherJob, workerId, "APPLIED");

    cancel(jobId, poster, BODY)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"))
        .andExpect(jsonPath("$.cancelReason").value(REASON));

    for (long id : List.of(applied1, applied2, accepted)) {
      Map<String, Object> row =
          jdbc.queryForMap(
              "SELECT status, canceled_by, cancel_reason FROM job_application WHERE id = ?", id);
      assertThat(row)
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "POSTER")
          .containsEntry("cancel_reason", REASON);
    }
    assertThat(jobRow(jobId))
        .containsEntry("status", "CANCELED")
        .containsEntry("cancel_reason", REASON);
    assertThat(
            jdbc.queryForMap(
                "SELECT status, canceled_by, cancel_reason FROM job_application WHERE id = ?",
                otherApplied))
        .containsEntry("status", "APPLIED")
        .containsEntry("canceled_by", null)
        .containsEntry("cancel_reason", null);
  }

  @Test
  @DisplayName(
      "[JOB-05] (E-16) ACCEPTED 지원의 근무 D-1(PENDING), D, D+1이 있을 때 오늘 D에 공고를 취소하면 D-1은 ATTENDED(SYSTEM)이고 D와 D+1 행은 삭제되며 accepted_count는 0이다")
  void splitsSchedulesAtToday() throws Exception {
    long jobId = job("OPEN", 1, today.minusDays(1), today, today.plusDays(1));
    long applicationId = accepted(jobId, workerId, today.minusDays(1), today, today.plusDays(1));

    cancel(jobId, poster, BODY).andExpect(status().isOk());

    List<Map<String, Object>> rows = schedules(applicationId);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0))
        .containsEntry("work_date", java.sql.Date.valueOf(today.minusDays(1)))
        .containsEntry("attendance", "ATTENDED")
        .containsEntry("checked_by", "SYSTEM");
    assertThat(rows.get(0).get("checked_at")).isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0, 0));
    assertThat(jobRow(jobId))
        .containsEntry("status", "CANCELED")
        .containsEntry("accepted_count", 0);
  }

  @Test
  @DisplayName(
      "[JOB-05] (E-16) ATTENDED가 1일 이상인 ACCEPTED 지원 2건이 있을 때 공고를 취소하면 두 지원 모두 CANCELED이고 ATTENDED 근무 행이 남는다")
  void keepsAttendedRowsOfBothApplications() throws Exception {
    long jobId = job("OPEN", 2, today.minusDays(1), today.plusDays(1));
    long first = acceptedApplication(jobId, workerId);
    long second = acceptedApplication(jobId, worker2Id);
    WorkScheduleFixture.attended(jdbc, first, workerId, today.minusDays(1), "POSTER");
    WorkScheduleFixture.pending(jdbc, first, workerId, today.plusDays(1));
    WorkScheduleFixture.attended(jdbc, second, worker2Id, today.minusDays(1), "POSTER");
    WorkScheduleFixture.pending(jdbc, second, worker2Id, today.plusDays(1));

    cancel(jobId, poster, BODY).andExpect(status().isOk());

    for (long id : List.of(first, second)) {
      assertThat(statusOf(id)).isEqualTo("CANCELED");
      assertThat(schedules(id)).hasSize(1);
      assertThat(schedules(id).get(0)).containsEntry("attendance", "ATTENDED");
    }
    assertThat(jobRow(jobId)).containsEntry("accepted_count", 0);
  }

  @Test
  @DisplayName(
      "[JOB-05] (E-16) 고른 날짜와 출근이 다른 ACCEPTED 지원 3건을 한 번에 취소하면 날짜별 수락 인원이 0이 되고, 지난 근무와 코드로 출근한 오늘 근무는 ATTENDED로 남으며, 출근이 있는 지원만 정산이 생긴다")
  void cancelsAcceptedApplicationsWithDifferentDates() throws Exception {
    LocalDate yesterday = today.minusDays(1);
    LocalDate tomorrow = today.plusDays(1);
    long jobId = job("OPEN", 0, yesterday, today, tomorrow);
    long all = accepted(jobId, workerId, yesterday, today, tomorrow);
    long code = accepted(jobId, worker2Id, today, tomorrow);
    long future = accepted(jobId, worker3Id, tomorrow);
    jdbc.update("UPDATE work_schedule SET checkin_type = 'CODE' WHERE application_id = ?", code);
    jdbc.update(
        "UPDATE job_post_date d SET accepted_count = (SELECT COUNT(*) FROM job_application_date a"
            + " JOIN job_application p ON p.id = a.application_id"
            + " WHERE p.job_post_id = d.job_post_id AND a.work_date = d.work_date)"
            + " WHERE d.job_post_id = ?",
        jobId);

    cancel(jobId, poster, BODY).andExpect(status().isOk());

    assertThat(List.of(statusOf(all), statusOf(code), statusOf(future))).containsOnly("CANCELED");
    assertThat(schedules(all)).hasSize(1);
    assertThat(schedules(all).get(0))
        .containsEntry("work_date", java.sql.Date.valueOf(yesterday))
        .containsEntry("attendance", "ATTENDED");
    assertThat(schedules(code)).hasSize(1);
    assertThat(schedules(code).get(0))
        .containsEntry("work_date", java.sql.Date.valueOf(today))
        .containsEntry("attendance", "ATTENDED");
    assertThat(schedules(future)).isEmpty();
    assertThat(
            jdbc.queryForList(
                "SELECT accepted_count FROM job_post_date WHERE job_post_id = ?",
                Integer.class,
                jobId))
        .containsExactly(0, 0, 0);
    assertThat(
            jdbc.queryForList(
                "SELECT application_id FROM settlement ORDER BY application_id", Long.class))
        .containsExactly(all, code);
  }

  @Test
  @DisplayName("[JOB-05] 정원이 찬 CLOSED 공고를 취소하면 CANCELED이고 OPEN으로 재오픈되지 않는다")
  void closedJobIsNotReopened() throws Exception {
    long jobId = job("CLOSED", 3, today.plusDays(2));
    jdbc.update("UPDATE job_post SET headcount = 1 WHERE id = ?", jobId);
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    accepted(jobId, workerId, today.plusDays(2));

    cancel(jobId, poster, BODY).andExpect(status().isOk());

    assertThat(jobRow(jobId))
        .containsEntry("status", "CANCELED")
        .containsEntry("accepted_count", 0);
  }

  @Test
  @DisplayName("[JOB-05] HIDDEN 공고를 구인자가 취소하면 409 INVALID_STATE이고 상태와 사유가 그대로다")
  void hiddenCannotBeCanceled() throws Exception {
    long jobId = job("HIDDEN", 0, today.plusDays(2));

    cancel(jobId, poster, BODY)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(jobRow(jobId))
        .containsEntry("status", "HIDDEN")
        .containsEntry("cancel_reason", null);
    assertThat(
            jdbc.queryForObject(
                "SELECT hidden_reason FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("사진이 부족합니다.");
  }

  @Test
  @DisplayName("[JOB-05] (E-16) 마지막 작업일이 오늘인 CLOSED 공고를 취소하면 200 CANCELED다")
  void closedOnLastWorkDateIsAllowed() throws Exception {
    long jobId = job("CLOSED", 0, today.minusDays(1), today);

    cancel(jobId, poster, BODY)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"));
  }

  @Test
  @DisplayName("[JOB-05] 사유가 없으면 400 INVALID_INPUT이고 field는 reason이며 공고는 그대로다")
  void missingReasonIsInvalid() throws Exception {
    long jobId = job("OPEN", 0, today.plusDays(2));

    cancel(jobId, poster, "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("필수 항목입니다. 값을 입력하거나 고르세요."));

    assertThat(jobRow(jobId)).containsEntry("status", "OPEN");
  }

  @Test
  @DisplayName("[JOB-05] 사유가 1자면 400 INVALID_INPUT이고 field는 reason이며 공고는 그대로다")
  void oneCharReasonIsInvalid() throws Exception {
    long jobId = job("OPEN", 0, today.plusDays(2));

    cancel(jobId, poster, "{\"reason\":\"가\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("사유는 2~500자로 입력하세요."));

    assertThat(jobRow(jobId)).containsEntry("status", "OPEN");
  }

  @Test
  @DisplayName("[JOB-05] 다른 회원의 OPEN 공고를 취소하면 403 FORBIDDEN이고 공고는 그대로다")
  void otherMemberOpenIsForbidden() throws Exception {
    long jobId = job("OPEN", 0, today.plusDays(2));

    cancel(jobId, other, BODY)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(jobRow(jobId)).containsEntry("status", "OPEN");
  }

  @Test
  @DisplayName("[JOB-05] (D12) 다른 회원의 HIDDEN 공고를 취소하면 404 NOT_FOUND다")
  void otherMemberHiddenIsNotFound() throws Exception {
    long jobId = job("HIDDEN", 0, today.plusDays(2));

    cancel(jobId, other, BODY)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(jobRow(jobId)).containsEntry("status", "HIDDEN");
  }

  @Test
  @DisplayName("[JOB-05] ADMIN이 취소하면 403 FORBIDDEN이고 공고는 그대로다")
  void adminIsForbidden() throws Exception {
    long jobId = job("OPEN", 0, today.plusDays(2));

    cancel(jobId, admin, BODY)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(jobRow(jobId)).containsEntry("status", "OPEN");
  }

  @Test
  @DisplayName("[APP-02] 날짜가 다른 ACCEPTED 지원 2건이 있는 공고를 구인자가 취소하면 모든 날짜의 수락 인원이 0이다")
  void cancelResetsEveryDate() throws Exception {
    LocalDate d1 = today.plusDays(2);
    LocalDate d2 = today.plusDays(3);
    LocalDate d3 = today.plusDays(4);
    long jobId = job("OPEN", 0, d1, d2, d3);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ? AND work_date = ?",
        1,
        jobId,
        d1);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ? AND work_date = ?",
        2,
        jobId,
        d2);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ? AND work_date = ?",
        1,
        jobId,
        d3);
    jdbc.update("UPDATE job_post SET headcount = 2 WHERE id = ?", jobId);
    long first = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED", List.of(d1, d2));
    long second = ApplicationFixture.insert(jdbc, jobId, worker2Id, "ACCEPTED", List.of(d2, d3));
    WorkScheduleFixture.pending(jdbc, first, workerId, d1);
    WorkScheduleFixture.pending(jdbc, first, workerId, d2);
    WorkScheduleFixture.pending(jdbc, second, worker2Id, d2);
    WorkScheduleFixture.pending(jdbc, second, worker2Id, d3);

    cancel(jobId, poster, BODY).andExpect(status().isOk());

    assertThat(
            jdbc.queryForList(
                "SELECT accepted_count FROM job_post_date WHERE job_post_id = ? ORDER BY"
                    + " work_date",
                Integer.class,
                jobId))
        .containsExactly(0, 0, 0);
  }

  private long job(String status, int acceptedCount, LocalDate... dates) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(dates));
    JobFixture.setAcceptedCount(jdbc, jobId, acceptedCount);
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

  private Map<String, Object> jobRow(long jobId) {
    return jdbc.queryForMap(
        "SELECT status, (SELECT MAX(accepted_count) FROM job_post_date d WHERE d.job_post_id ="
            + " job_post.id) AS accepted_count, cancel_reason FROM job_post WHERE id = ?",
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

  private ResultActions cancel(long jobId, MockHttpSession session, String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/jobs/{id}/cancel", jobId))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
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
