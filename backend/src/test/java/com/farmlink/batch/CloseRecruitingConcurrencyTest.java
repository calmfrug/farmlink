package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.CanceledBy;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.service.DailyBatchTasks;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.DeadlockWatch;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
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
  private static final int REJECTED = 400;
  private static final long GATE_SECONDS = 5;
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDateTime CANCELED_AT = LocalDateTime.of(2031, 4, 1, 12, 0);

  @Autowired DailyBatchTasks dailyBatchTasks;
  @Autowired ApplicationMapper mapper;
  @Autowired ApplicationService applicationService;
  @Autowired MemberService memberService;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_application_date");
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
            return DeadlockWatch.outcome(
                () -> tx.execute(s -> dailyBatchTasks.closeRecruiting(TARGET, List.of(started))));
          });
      suspendOutcome =
          DeadlockWatch.outcome(() ->
              tx.execute(s -> {
                mapper.findByIdForUpdate(aToStarted);
                suspendLocked.countDown();
                awaitDoneOrLockWait(batch);
                mapper.cancel(
                    aToStarted, ApplicationStatus.APPLIED, CanceledBy.SYSTEM, CANCELED_AT, null);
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
      "[NOT-02] (E-14) 모집 마감 배치가 지원 잠금을 기다리는 동안 작업자가 먼저 취소한 지원에는 APPLICATION_RECRUITING_CLOSED가 없고 배치가 취소한 지원에만 한 건 생긴다")
  void closeRecruitingNotifiesOnlyApplicationsItCanceled() throws Exception {
    long a = MemberFixture.insert(jdbc, encoder, "crc-a@farm.com", "USER", "ACTIVE");
    long c = MemberFixture.insert(jdbc, encoder, "crc-c@farm.com", "USER", "ACTIVE");
    long d = MemberFixture.insert(jdbc, encoder, "crc-d@farm.com", "USER", "ACTIVE");
    long started = JobFixture.insert(jdbc, c, "OPEN", CREATED_AT, List.of(TARGET));
    long canceledByWorker = ApplicationFixture.insert(jdbc, started, a, "APPLIED");
    long canceledByBatch = ApplicationFixture.insert(jdbc, started, d, "APPLIED");
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch workerLocked = new CountDownLatch(1);

    String workerOutcome;
    String batchOutcome;
    try (var executor = Executors.newFixedThreadPool(1)) {
      Future<String> batch =
          executor.submit(() -> {
            workerLocked.await(GATE_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(
                () -> tx.execute(s -> dailyBatchTasks.closeRecruiting(TARGET, List.of(started))));
          });
      workerOutcome =
          DeadlockWatch.outcome(() ->
              tx.execute(s -> {
                mapper.findByIdForUpdate(canceledByWorker);
                workerLocked.countDown();
                awaitDoneOrLockWait(batch);
                mapper.cancel(
                    canceledByWorker,
                    ApplicationStatus.APPLIED,
                    CanceledBy.APPLICANT,
                    CANCELED_AT,
                    null);
                return null;
              }));
      batchOutcome = batch.get();
    }

    assertThat(workerOutcome).isEqualTo("OK");
    assertThat(batchOutcome).isEqualTo("OK");
    assertThat(
            jdbc.queryForObject(
                "SELECT canceled_by FROM job_application WHERE id = ?",
                String.class,
                canceledByWorker))
        .isEqualTo("APPLICANT");
    assertThat(
            jdbc.queryForList(
                "SELECT application_id, member_id FROM notification"
                    + " WHERE type = 'APPLICATION_RECRUITING_CLOSED'"))
        .containsExactly(Map.of("application_id", canceledByBatch, "member_id", d));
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
            return DeadlockWatch.outcome(() ->
                tx.execute(s -> dailyBatchTasks.closeRecruiting(TARGET, List.of(jobLow, jobHigh))));
          });
      suspendOutcome =
          DeadlockWatch.outcome(() ->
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

  @Test
  @DisplayName(
      "[BAT-01] (E-14) 공고 id 순서와 구인자 id 순서가 엇갈린 두 공고를 모집 마감 배치가 닫는 동안 차단이 두 구인자를 id 순서로 잠가도 교착 없이 두 쪽 모두 성공한다")
  void closeRecruitingDoesNotDeadlockWithBlockLockingTwoPosters() throws Exception {
    long posterLow = MemberFixture.insert(jdbc, encoder, "crc-low@farm.com", "USER", "ACTIVE");
    long posterHigh = MemberFixture.insert(jdbc, encoder, "crc-high@farm.com", "USER", "ACTIVE");
    long jobOfHigh = JobFixture.insert(jdbc, posterHigh, "OPEN", CREATED_AT, List.of(TARGET));
    long jobOfLow = JobFixture.insert(jdbc, posterLow, "OPEN", CREATED_AT, List.of(TARGET));
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch blockLocked = new CountDownLatch(1);

    String blockOutcome;
    String batchOutcome;
    try (var executor = Executors.newFixedThreadPool(1)) {
      Future<String> batch =
          executor.submit(() -> {
            blockLocked.await(GATE_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(() ->
                tx.execute(
                    s -> dailyBatchTasks.closeRecruiting(TARGET, List.of(jobOfHigh, jobOfLow))));
          });
      blockOutcome =
          DeadlockWatch.outcome(() ->
              tx.execute(s -> {
                memberService.lockMixed(List.of(posterLow), List.of());
                blockLocked.countDown();
                awaitDoneOrLockWait(batch);
                return memberService.lockMixed(List.of(posterHigh), List.of());
              }));
      batchOutcome = batch.get();
    }

    assertThat(blockOutcome).isEqualTo("OK");
    assertThat(batchOutcome).isEqualTo("OK");
    assertThat(status("job_post", jobOfHigh)).isEqualTo("CLOSED");
    assertThat(status("job_post", jobOfLow)).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName(
      "[JOB-05] (E-14, E-16) 거절한 지원이 많은 CLOSED 공고에서 모집 마감 배치가 APPLIED 지원을 잠근 동안 공고 취소가 겹쳐도 교착 없이 두 쪽 모두 성공한다")
  void closeRecruitingDoesNotDeadlockWithJobCancel() throws Exception {
    long poster = MemberFixture.insert(jdbc, encoder, "crc-c@farm.com", "USER", "ACTIVE");
    MemberFixture.insertMany(jdbc, "crc-m-", REJECTED + 2, "ACTIVE");
    List<Long> workers =
        jdbc.queryForList(
            "SELECT id FROM member WHERE email LIKE 'crc-m-%' ORDER BY id", Long.class);
    long job = JobFixture.insert(jdbc, poster, "CLOSED", CREATED_AT, List.of(TARGET));
    long first = ApplicationFixture.insert(jdbc, job, workers.get(0), "APPLIED");
    long second = ApplicationFixture.insert(jdbc, job, workers.get(1), "APPLIED");
    for (Long worker : workers.subList(2, workers.size())) {
      ApplicationFixture.insert(jdbc, job, worker, "REJECTED");
    }
    long finished = JobFixture.insert(jdbc, poster, "COMPLETED");
    for (Long worker : workers.subList(0, HISTORY)) {
      ApplicationFixture.insert(jdbc, finished, worker, "REJECTED");
    }
    jdbc.execute("ANALYZE TABLE job_application");
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch batchLocked = new CountDownLatch(1);

    String batchOutcome;
    String cancelOutcome;
    try (var executor = Executors.newFixedThreadPool(1)) {
      Future<String> cancel =
          executor.submit(() -> {
            batchLocked.await(GATE_SECONDS, TimeUnit.SECONDS);
            return DeadlockWatch.outcome(() ->
                tx.execute(s -> {
                  applicationService.cancelAllByJob(job, CANCELED_AT, "일정이 바뀌었습니다.", false);
                  return null;
                }));
          });
      batchOutcome =
          DeadlockWatch.outcome(() ->
              tx.execute(s -> {
                mapper.findByIdForUpdate(first);
                batchLocked.countDown();
                awaitDoneOrLockWait(cancel);
                return dailyBatchTasks.closeRecruiting(TARGET, List.of(job));
              }));
      cancelOutcome = cancel.get();
    }

    assertThat(batchOutcome).isEqualTo("OK");
    assertThat(cancelOutcome).isEqualTo("OK");
    assertThat(status("job_application", first)).isEqualTo("CANCELED");
    assertThat(status("job_application", second)).isEqualTo("CANCELED");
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
}
