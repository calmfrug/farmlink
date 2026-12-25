package com.farmlink.settlement;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.transaction.annotation.Transactional;

@Transactional
class SettlementCancelApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private LocalDate today;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
  }

  @Test
  @DisplayName(
      "[PAY-01] (E-16) D-1이 PENDING인 ACCEPTED 지원을 오늘 D에 구인자가 취소하면 work_days 1인 UNPAID 정산이 생긴다")
  void posterCancelCreatesSettlement() throws Exception {
    long jobId = job(today.minusDays(1), today.plusDays(1));
    long applicationId = accepted(jobId, workerId, today.minusDays(1), today.plusDays(1));

    mockMvc
        .perform(
            withToken(post("/api/applications/{id}/cancel", applicationId))
                .session(login("poster@farm.com")))
        .andExpect(status().isOk());

    assertThat(
            jdbc.queryForMap(
                "SELECT status, work_days, amount FROM settlement WHERE application_id = ?",
                applicationId))
        .containsEntry("status", "UNPAID")
        .containsEntry("work_days", 1)
        .containsEntry("amount", 120000);
  }

  @Test
  @DisplayName("[PAY-01] (E-16) 근무가 모두 오늘 이후인 ACCEPTED 지원을 취소하면 정산이 없다")
  void cancelWithoutAttendanceCreatesNothing() throws Exception {
    long jobId = job(today, today.plusDays(1));
    long applicationId = accepted(jobId, workerId, today, today.plusDays(1));

    mockMvc
        .perform(
            withToken(post("/api/applications/{id}/cancel", applicationId))
                .session(login("worker@farm.com")))
        .andExpect(status().isOk());

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class)).isZero();
  }

  @Test
  @DisplayName("[PAY-01] (E-16) ATTENDED 날이 있는 ACCEPTED 지원 2건이 있는 공고를 취소하면 지원마다 정산 1건씩 2건이다")
  void jobCancelCreatesSettlementPerApplication() throws Exception {
    long worker2 = MemberFixture.insert(jdbc, encoder, "worker2@farm.com", "USER", "ACTIVE");
    long jobId = job(today.minusDays(1), today.plusDays(1));
    long a1 = accepted(jobId, workerId, today.minusDays(1), today.plusDays(1));
    long a2 = accepted(jobId, worker2, today.minusDays(1), today.plusDays(1));
    jdbc.update("UPDATE job_post_date SET accepted_count = 2 WHERE job_post_id = ?", jobId);

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/cancel", jobId))
                .session(login("poster@farm.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
        .andExpect(status().isOk());

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class)).isEqualTo(2);
    for (long applicationId : List.of(a1, a2)) {
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM settlement WHERE application_id = ? AND work_days = 1",
                  Integer.class,
                  applicationId))
          .isEqualTo(1);
    }
  }

  private long job(LocalDate... dates) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(dates));
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = accepted_count + 1 WHERE job_post_id = ?",
        jobId);
    return jobId;
  }

  private long accepted(long jobId, long worker, LocalDate... dates) {
    long applicationId = ApplicationFixture.insert(jdbc, jobId, worker, "ACCEPTED");
    for (LocalDate date : dates) {
      WorkScheduleFixture.pending(jdbc, applicationId, worker, date);
    }
    return applicationId;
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
