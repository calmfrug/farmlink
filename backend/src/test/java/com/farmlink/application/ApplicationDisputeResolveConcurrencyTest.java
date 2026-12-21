package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.DeadlockWatch;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationDisputeResolveConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDate DAY1 = TODAY.minusDays(4);
  private static final LocalDate DAY2 = TODAY.minusDays(3);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;

  private long posterId;
  private long workerId;
  private long applicationId;
  private long disputeId;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, passwordEncoder, "drc-poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, passwordEncoder, "drc-worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, passwordEncoder, "drc-admin1@farm.com", "ADMIN", "ACTIVE");
    MemberFixture.insert(jdbc, passwordEncoder, "drc-admin2@farm.com", "ADMIN", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "CLOSED", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(DAY1, DAY2));
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'drc-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-04] 같은 이의에 두 관리자가 인정과 기각을 동시에 보내면 하나만 200이고 나머지는 409 INVALID_STATE이며 정산은 많아야 1건이다")
  void sameDisputeResolvedOnce() throws Exception {
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, DAY1, "POSTER");
    disputeId = disputed(DAY2);
    MockHttpSession admin1 = login("drc-admin1@farm.com");
    MockHttpSession admin2 = login("drc-admin2@farm.com");

    CountDownLatch start = new CountDownLatch(1);
    List<String> outcomes = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(4)) {
      List<Future<String>> futures = new ArrayList<>();
      futures.add(executor.submit(resolve(admin1, "accept", start)));
      futures.add(executor.submit(resolve(admin2, "dismiss", start)));
      futures.add(executor.submit(resolve(admin1, "dismiss", start)));
      futures.add(executor.submit(resolve(admin2, "accept", start)));
      start.countDown();
      for (var future : futures) {
        outcomes.add(future.get());
      }
    }

    assertThat(outcomes.stream().filter(o -> o.equals("200")).count()).isEqualTo(1);
    assertThat(outcomes.stream().filter(o -> o.equals("409 INVALID_STATE")).count()).isEqualTo(3);
    String disputeStatus =
        jdbc.queryForObject(
            "SELECT status FROM attendance_dispute WHERE id = ?", String.class, disputeId);
    assertThat(disputeStatus).isIn("ACCEPTED", "DISMISSED");
    assertThat(settlementCount()).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT work_days FROM settlement WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(disputeStatus.equals("ACCEPTED") ? 2 : 1);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo("COMPLETED");
  }

  @Test
  @DisplayName(
      "[APP-04] 마지막 날만 DISPUTED이고 남은 날이 PENDING일 때 판정과 자동 출근 배치를 동시에 실행하면 교착이 없고 지원은 COMPLETED, 정산은 1건이다(경로별 잠금)")
  void resolveVersusAutoAttend() throws Exception {
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, DAY1);
    disputeId = disputed(DAY2);
    MockHttpSession admin = login("drc-admin1@farm.com");
    TransactionTemplate tx = new TransactionTemplate(transactionManager);

    CountDownLatch start = new CountDownLatch(1);
    String resolveOutcome;
    String autoOutcome;
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> resolve = executor.submit(resolve(admin, "accept", start));
      Future<String> auto =
          executor.submit(() -> {
            start.await();
            return DeadlockWatch.outcome(() ->
                tx.execute(s -> {
                  applicationService.autoAttend(List.of(applicationId), TODAY);
                  return null;
                }));
          });
      start.countDown();
      resolveOutcome = resolve.get();
      autoOutcome = auto.get();
    }

    assertThat(resolveOutcome).isEqualTo("200");
    assertThat(autoOutcome)
        .satisfiesAnyOf(
            o -> assertThat(o).isEqualTo("OK"), o -> assertThat(o).startsWith("BusinessException"));
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo("COMPLETED");
    assertThat(settlementCount()).isEqualTo(1);
  }

  private long disputed(LocalDate workDate) {
    WorkScheduleFixture.disputed(jdbc, applicationId, workerId, posterId, workDate);
    return jdbc.queryForObject(
        "SELECT id FROM attendance_dispute WHERE application_id = ?", Long.class, applicationId);
  }

  private int settlementCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM settlement WHERE application_id = ?", Integer.class, applicationId);
  }

  private Callable<String> resolve(MockHttpSession session, String action, CountDownLatch start) {
    return () -> {
      start.await();
      MockHttpServletResponse response =
          mockMvc
              .perform(
                  withToken(post("/api/admin/attendance-disputes/{id}/{action}", disputeId, action))
                      .session(session)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content("{\"comment\":\"현장 기록을 확인했습니다.\"}"))
              .andReturn()
              .getResponse();
      if (response.getStatus() == 200) {
        return "200";
      }
      String body = response.getContentAsString();
      return body.contains("INVALID_STATE")
          ? response.getStatus() + " INVALID_STATE"
          : response.getStatus() + " " + body;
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
