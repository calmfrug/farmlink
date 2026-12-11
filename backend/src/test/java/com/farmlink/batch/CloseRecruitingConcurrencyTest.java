package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.service.DailyBatchTasks;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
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

class CloseRecruitingConcurrencyTest extends IntegrationTestBase {

  private static final int HISTORY = 300;
  private static final long GATE_SECONDS = 5;
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDateTime CANCELED_AT = LocalDateTime.of(2031, 4, 1, 12, 0);

  @Autowired DailyBatchTasks dailyBatchTasks;
  @Autowired ApplicationMapper mapper;
  @Autowired ApplicationService applicationService;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'crc-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-14) 정지가 첫 작업일이 지난 공고의 APPLIED 지원을 잠근 동안 모집 마감 배치가 실행되고 정지가 그 지원을 취소해도 교착 없이 두 쪽 모두 성공한다")
  void closeRecruitingDoesNotDeadlockWithSuspend() throws Exception {
    long a = MemberFixture.insert(jdbc, encoder, "crc-a@farm.com", "USER", "ACTIVE");
    long c = MemberFixture.insert(jdbc, encoder, "crc-c@farm.com", "USER", "ACTIVE");
    long d = MemberFixture.insert(jdbc, encoder, "crc-d@farm.com", "USER", "ACTIVE");
    long started = JobFixture.insert(jdbc, c, "OPEN", CREATED_AT, List.of(TARGET));
    long aToStarted = ApplicationFixture.insert(jdbc, started, a, "APPLIED");
    long dToStarted = ApplicationFixture.insert(jdbc, started, d, "APPLIED");
    for (int i = 0; i < HISTORY; i++) {
      ApplicationFixture.insert(jdbc, JobFixture.insert(jdbc, c, "COMPLETED"), d, "CANCELED");
    }
    jdbc.execute("ANALYZE TABLE job_application");
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch suspendLocked = new CountDownLatch(1);

    String suspendOutcome;
    String batchOutcome;
    try (var executor = Executors.newFixedThreadPool(1)) {
      Future<String> batch =
          executor.submit(() -> {
            suspendLocked.await(GATE_SECONDS, TimeUnit.SECONDS);
            return outcome(() -> tx.execute(s -> dailyBatchTasks.closeRecruiting(TARGET)));
          });
      suspendOutcome =
          outcome(() ->
              tx.execute(s -> {
                mapper.findByIdForUpdate(aToStarted);
                suspendLocked.countDown();
                awaitDoneOrLockWait(batch);
                mapper.cancel(aToStarted, CanceledBy.SYSTEM, CANCELED_AT, null);
                return null;
              }));
      batchOutcome = batch.get();
    }

    assertThat(suspendOutcome).isEqualTo("OK");
    assertThat(batchOutcome).isEqualTo("OK");
    assertThat(status("job_post", started)).isEqualTo("CLOSED");
    assertThat(status("job_application", aToStarted)).isEqualTo("CANCELED");
    assertThat(status("job_application", dToStarted)).isEqualTo("CANCELED");
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-14) 같은 작업자가 id가 큰 공고에 먼저, 작은 공고에 나중에 지원해 지원 id 순서와 공고 id 순서가 엇갈려도 정지의 지원 취소와 모집 마감 배치가 교착 없이 두 쪽 모두 성공한다")
  void closeRecruitingDoesNotDeadlockWithSuspendLockingTwoApplicationsInIdOrder() throws Exception {
    long w = MemberFixture.insert(jdbc, encoder, "crc-w@farm.com", "USER", "ACTIVE");
    long c = MemberFixture.insert(jdbc, encoder, "crc-c@farm.com", "USER", "ACTIVE");
    long d = MemberFixture.insert(jdbc, encoder, "crc-d@farm.com", "USER", "ACTIVE");
    long jobLow = JobFixture.insert(jdbc, c, "OPEN", CREATED_AT, List.of(TARGET));
    long jobHigh = JobFixture.insert(jdbc, c, "OPEN", CREATED_AT, List.of(TARGET));
    long appToJobHigh = ApplicationFixture.insert(jdbc, jobHigh, w, "APPLIED");
    long appToJobLow = ApplicationFixture.insert(jdbc, jobLow, w, "APPLIED");
    for (int i = 0; i < HISTORY; i++) {
      ApplicationFixture.insert(jdbc, JobFixture.insert(jdbc, c, "COMPLETED"), d, "CANCELED");
    }
    jdbc.execute("ANALYZE TABLE job_application");
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch suspendLocked = new CountDownLatch(1);

    String suspendOutcome;
    String batchOutcome;
    try (var executor = Executors.newFixedThreadPool(1)) {
      Future<String> batch =
          executor.submit(() -> {
            suspendLocked.await(GATE_SECONDS, TimeUnit.SECONDS);
            return outcome(() -> tx.execute(s -> dailyBatchTasks.closeRecruiting(TARGET)));
          });
      suspendOutcome =
          outcome(() ->
              tx.execute(s -> {
                mapper.findByIdForUpdate(appToJobHigh);
                suspendLocked.countDown();
                awaitDoneOrLockWait(batch);
                return applicationService.cancelAppliedByMember(w);
              }));
      batchOutcome = batch.get();
    }

    assertThat(appToJobHigh).isLessThan(appToJobLow);
    assertThat(jobLow).isLessThan(jobHigh);
    assertThat(suspendOutcome).isEqualTo("OK");
    assertThat(batchOutcome).isEqualTo("OK");
    assertThat(status("job_post", jobLow)).isEqualTo("CLOSED");
    assertThat(status("job_post", jobHigh)).isEqualTo("CLOSED");
    assertThat(status("job_application", appToJobHigh)).isEqualTo("CANCELED");
    assertThat(status("job_application", appToJobLow)).isEqualTo("CANCELED");
  }

  private static void awaitDoneOrLockWait(Future<?> batch) {
    JdbcTemplate root =
        new JdbcTemplate(
            new DriverManagerDataSource(
                IntegrationTestBase.jdbcUrl(), "root", IntegrationTestBase.dbPassword()));
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(GATE_SECONDS);
    while (System.nanoTime() < deadline) {
      if (batch.isDone()) {
        return;
      }
      Integer waits =
          root.queryForObject(
              "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
      if (waits != null && waits > 0) {
        return;
      }
    }
    throw new IllegalStateException("batch side neither finished nor waited for a lock");
  }

  private String status(String table, long id) {
    return jdbc.queryForObject("SELECT status FROM " + table + " WHERE id = ?", String.class, id);
  }

  private static String outcome(Callable<?> call) {
    try {
      call.call();
      return "OK";
    } catch (Exception e) {
      return e.getClass().getSimpleName() + ": " + e.getMessage();
    }
  }
}
