package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.DeadlockWatch;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationAutoAttendConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDate LAST_DAY = LocalDate.of(2031, 3, 28);
  private static final long GATE_SECONDS = 10;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;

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
    jdbc.update("DELETE FROM member WHERE email LIKE 'aac-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-04] 마지막 날만 PENDING인 대상 지원에 구인자의 그 날 출근 체크와 autoAttend를 동시에 보내면 근무는 한 번만 바뀌고 지원은 COMPLETED, 정산은 1건이며 진 쪽은 409 INVALID_STATE 또는 BusinessException이다")
  void checkVersusAutoAttend() throws Exception {
    long posterId =
        MemberFixture.insert(jdbc, passwordEncoder, "aac-poster@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, passwordEncoder, "aac-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "CLOSED",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LAST_DAY.minusDays(1), LAST_DAY));
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, LAST_DAY.minusDays(1), "POSTER");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, LAST_DAY);
    long scheduleId = WorkScheduleFixture.idOf(jdbc, applicationId, LAST_DAY);
    MockHttpSession poster = login("aac-poster@farm.com");
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch gateLocked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CountDownLatch start = new CountDownLatch(1);

    String checkOutcome;
    String autoOutcome;
    try (var executor = Executors.newFixedThreadPool(3)) {
      Future<?> gate =
          executor.submit(() ->
              tx.execute(s -> {
                jdbc.queryForList(
                    "SELECT id FROM job_post WHERE id = ? FOR UPDATE", Long.class, jobId);
                gateLocked.countDown();
                awaitQuietly(release);
                return null;
              }));
      assertThat(gateLocked.await(GATE_SECONDS, TimeUnit.SECONDS)).isTrue();
      Future<String> check =
          executor.submit(() -> {
            start.await();
            return checkOutcome(scheduleId, poster);
          });
      Future<String> auto =
          executor.submit(() -> {
            start.await();
            return autoOutcome(tx, applicationId);
          });
      start.countDown();
      awaitBothWaitingOrDone(check, auto);
      release.countDown();
      gate.get();
      checkOutcome = check.get();
      autoOutcome = auto.get();
    }

    boolean checkWon = checkOutcome.equals("200");
    boolean autoWon = autoOutcome.equals("OK");
    assertThat(checkWon ^ autoWon)
        .as("check=%s, autoAttend=%s", checkOutcome, autoOutcome)
        .isTrue();
    assertThat(checkWon ? autoOutcome : checkOutcome)
        .isIn("BusinessException INVALID_STATE", "409 INVALID_STATE");
    assertThat(
            jdbc.queryForMap(
                "SELECT attendance, checked_by FROM work_schedule WHERE id = ?", scheduleId))
        .containsEntry("attendance", "ATTENDED")
        .containsEntry("checked_by", checkWon ? "POSTER" : "SYSTEM");
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo("COMPLETED");
    List<Map<String, Object>> settlements =
        jdbc.queryForList(
            "SELECT work_days FROM settlement WHERE application_id = ?", applicationId);
    assertThat(settlements)
        .singleElement()
        .satisfies(s -> assertThat(s).containsEntry("work_days", 2));
  }

  private String checkOutcome(long scheduleId, MockHttpSession session) throws Exception {
    MockHttpServletResponse response =
        mockMvc
            .perform(
                withToken(patch("/api/schedules/{id}/attendance", scheduleId))
                    .session(session)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"attendance\":\"ATTENDED\"}"))
            .andReturn()
            .getResponse();
    if (response.getStatus() == 200) {
      return "200";
    }
    String body = response.getContentAsString();
    return body.contains("INVALID_STATE")
        ? response.getStatus() + " INVALID_STATE"
        : response.getStatus() + " " + body;
  }

  private String autoOutcome(TransactionTemplate tx, long applicationId) {
    try {
      tx.executeWithoutResult(s -> applicationService.autoAttend(List.of(applicationId), TARGET));
      return "OK";
    } catch (BusinessException e) {
      return "BusinessException " + e.errorCode();
    } catch (RuntimeException e) {
      DeadlockWatch.record(e);
      return e.getClass().getSimpleName() + ": " + e.getMessage();
    }
  }

  private static void awaitBothWaitingOrDone(Future<?> check, Future<?> auto) {
    JdbcTemplate root =
        new JdbcTemplate(
            new DriverManagerDataSource(
                IntegrationTestBase.jdbcUrl(), "root", IntegrationTestBase.dbPassword()));
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(GATE_SECONDS);
    while (System.nanoTime() < deadline) {
      if (check.isDone() && auto.isDone()) {
        return;
      }
      Integer waits =
          root.queryForObject(
              "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
      if (waits != null && waits >= 2) {
        return;
      }
    }
    throw new IllegalStateException("check and autoAttend neither finished nor waited for a lock");
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      latch.await(GATE_SECONDS * 2, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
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
