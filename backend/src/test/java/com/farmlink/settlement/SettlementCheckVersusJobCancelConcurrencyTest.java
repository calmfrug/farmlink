package com.farmlink.settlement;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class SettlementCheckVersusJobCancelConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int PER_SIDE = 50;
  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @BeforeEach
  void fixClock() {
    doReturn(NOW).when(clock).instant();
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'sj-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[PAY-01] 근무 D-1(PENDING)과 D+1(PENDING)인 ACCEPTED 지원에 D-1 ATTENDED 체크 50건과 공고 취소 50건을 동시에 보내면 공고 취소 성공 1, 체크 성공 0 또는 1, 최종 지원 CANCELED이고 정산은 정확히 1건, work_days 1이다")
  void checkVersusJobCancel() throws Exception {
    LocalDate today = LocalDate.now(clock);
    long posterId = MemberFixture.insert(jdbc, encoder, "sj-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "sj-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(today.minusDays(1), today.plusDays(1)));
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today.minusDays(1));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today.plusDays(1));
    long scheduleId = WorkScheduleFixture.idOf(jdbc, applicationId, today.minusDays(1));
    MockHttpSession poster = login("sj-poster@farm.com");

    CountDownLatch start = new CountDownLatch(1);
    List<Integer> checks = new ArrayList<>();
    List<Integer> cancels = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(PER_SIDE * 2)) {
      List<Future<Integer>> checkFutures = new ArrayList<>();
      List<Future<Integer>> cancelFutures = new ArrayList<>();
      for (int i = 0; i < PER_SIDE; i++) {
        checkFutures.add(executor.submit(check(scheduleId, poster, start)));
        cancelFutures.add(executor.submit(cancel(jobId, poster, start)));
      }
      start.countDown();
      for (var f : checkFutures) checks.add(f.get());
      for (var f : cancelFutures) cancels.add(f.get());
    }

    assertThat(cancels.stream().filter(s -> s == 200).count()).isEqualTo(1);
    assertThat(checks.stream().filter(s -> s == 200).count()).isBetween(0L, 1L);
    assertThat(checks).allMatch(s -> s == 200 || s == 409);
    assertThat(cancels).allMatch(s -> s == 200 || s == 409);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo("CANCELED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM settlement WHERE application_id = ? AND work_days = 1",
                Integer.class,
                applicationId))
        .isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class)).isEqualTo(1);
  }

  private Callable<Integer> check(long scheduleId, MockHttpSession session, CountDownLatch start) {
    return () -> {
      start.await();
      return mockMvc
          .perform(
              withToken(patch("/api/schedules/{id}/attendance", scheduleId))
                  .session(session)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"attendance\":\"ATTENDED\"}"))
          .andReturn()
          .getResponse()
          .getStatus();
    };
  }

  private Callable<Integer> cancel(long jobId, MockHttpSession session, CountDownLatch start) {
    return () -> {
      start.await();
      return mockMvc
          .perform(
              withToken(post("/api/jobs/{id}/cancel", jobId))
                  .session(session)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
          .andReturn()
          .getResponse()
          .getStatus();
    };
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
