package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.DeadlockWatch;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationCancelAppliedBetweenConcurrencyTest extends IntegrationTestBase {

  private static final int HISTORY = 300;
  private static final int JOBS_OF_B = 30;
  private static final long GATE_SECONDS = 5;
  private static final LocalDateTime CANCELED_AT = LocalDateTime.of(2031, 4, 1, 12, 0);

  @Autowired ApplicationService applicationService;
  @Autowired ApplicationMapper mapper;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'cabc-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[RPT-06] (E-11) 제3자 C의 정지가 A의 C 공고 지원을 잠근 동안 A·B 차단의 cancelAppliedBetween이 실행되고 정지가 그 지원을 취소해도 교착 없이 두 쪽 모두 성공한다")
  void blockCancelDoesNotDeadlockWithThirdPartySuspend() throws Exception {
    long a = MemberFixture.insert(jdbc, encoder, "cabc-a@farm.com", "USER", "ACTIVE");
    long b = MemberFixture.insert(jdbc, encoder, "cabc-b@farm.com", "USER", "ACTIVE");
    long c = MemberFixture.insert(jdbc, encoder, "cabc-c@farm.com", "USER", "ACTIVE");
    long d = MemberFixture.insert(jdbc, encoder, "cabc-d@farm.com", "USER", "ACTIVE");
    long aToC = ApplicationFixture.insert(jdbc, JobFixture.insert(jdbc, c, "OPEN"), a, "APPLIED");
    List<Long> jobsOfB = new ArrayList<>();
    for (int i = 0; i < JOBS_OF_B; i++) {
      jobsOfB.add(JobFixture.insert(jdbc, b, "OPEN"));
    }
    long aToB = ApplicationFixture.insert(jdbc, jobsOfB.get(0), a, "APPLIED");
    for (int i = 0; i < HISTORY; i++) {
      ApplicationFixture.insert(jdbc, JobFixture.insert(jdbc, d, "COMPLETED"), a, "CANCELED");
    }
    jdbc.execute("ANALYZE TABLE job_application");
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch suspendLocked = new CountDownLatch(1);

    String suspendOutcome;
    String blockOutcome;
    try (var executor = Executors.newFixedThreadPool(1)) {
      Future<String> block =
          executor.submit(() -> {
            suspendLocked.await(GATE_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(
                () -> tx.execute(s -> applicationService.cancelAppliedBetween(a, b)));
          });
      suspendOutcome =
          DeadlockWatch.outcome(() ->
              tx.execute(s -> {
                mapper.findByIdForUpdate(aToC);
                suspendLocked.countDown();
                awaitDoneOrLockWait(block);
                mapper.cancel(
                    aToC, ApplicationStatus.APPLIED, CanceledBy.SYSTEM, CANCELED_AT, null);
                return null;
              }));
      blockOutcome = block.get();
    }

    assertThat(suspendOutcome).isEqualTo("OK");
    assertThat(blockOutcome).isEqualTo("OK");
    assertThat(status(aToC)).isEqualTo("CANCELED");
    assertThat(status(aToB)).isEqualTo("CANCELED");
  }

  private static void awaitDoneOrLockWait(Future<?> block) {
    JdbcTemplate root =
        new JdbcTemplate(
            new DriverManagerDataSource(
                IntegrationTestBase.jdbcUrl(), "root", IntegrationTestBase.dbPassword()));
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(GATE_SECONDS);
    while (System.nanoTime() < deadline) {
      if (block.isDone()) {
        return;
      }
      Integer waits =
          root.queryForObject(
              "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
      if (waits != null && waits > 0) {
        return;
      }
    }
    throw new IllegalStateException("block side neither finished nor waited for a lock");
  }

  private String status(long id) {
    return jdbc.queryForObject("SELECT status FROM job_application WHERE id = ?", String.class, id);
  }
}
