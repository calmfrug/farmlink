package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class PurgeNotificationsBatchTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDateTime NOTIFICATION_KEPT = LocalDateTime.of(2031, 1, 1, 0, 0);
  private static final LocalDateTime NOTIFICATION_EXPIRED = NOTIFICATION_KEPT.minusSeconds(1);
  private static final LocalDateTime OUTBOX_EXPIRED = LocalDateTime.of(2031, 3, 1, 23, 59, 59);
  private static final LocalDateTime OUTBOX_KEPT = LocalDateTime.of(2031, 3, 2, 0, 0);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired DataSource dataSource;

  private final JdbcTemplate root =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), "root", dbPassword()));

  private long memberId;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    deleteTestRows();
    doReturn(NOW).when(clock).instant();
    MemberFixture.insertMany(jdbc, "pnb-", 1, "ACTIVE");
    memberId = jdbc.queryForObject("SELECT id FROM member WHERE email LIKE 'pnb-%'", Long.class);
  }

  @AfterEach
  void tearDown() {
    Mockito.reset(dailyBatchTasks);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    deleteTestRows();
  }

  @Test
  @DisplayName(
      "[BAT-01] 만든 날짜 + 90일이 targetDate인 알림과 만든 날짜 + 30일이 targetDate인 SENT·SKIPPED·FAILED 발송 기록, 만든 날짜 + 90일이 targetDate인 PENDING 발송 기록은 PURGE_NOTIFICATIONS가 지우고, 하루 늦게 만든 행은 남는다")
  void purgesRowsPastRetention() {
    long expired = notification(NOTIFICATION_EXPIRED);
    long kept = notification(NOTIFICATION_KEPT);
    long sent = outbox(notification(OUTBOX_KEPT), "SENT", OUTBOX_EXPIRED);
    long skipped = outbox(notification(OUTBOX_KEPT), "SKIPPED", OUTBOX_EXPIRED);
    long failed = outbox(notification(OUTBOX_KEPT), "FAILED", OUTBOX_EXPIRED);
    long recentSent = outbox(notification(OUTBOX_KEPT), "SENT", OUTBOX_KEPT);
    long expiredPending = outbox(notification(OUTBOX_KEPT), "PENDING", NOTIFICATION_EXPIRED);
    long pending = outbox(notification(OUTBOX_KEPT), "PENDING", NOTIFICATION_KEPT);

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(ids("notification")).contains(kept).doesNotContain(expired).hasSize(7);
    assertThat(ids("notification_outbox"))
        .containsExactlyInAnyOrder(recentSent, pending)
        .doesNotContain(sent, skipped, failed, expiredPending);
    assertThat(step(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 5L)
        .containsEntry("WRITE_COUNT", 5L);
  }

  @Test
  @DisplayName(
      "[BAT-01] 보관 기간이 지난 알림이 2,500건이면 PURGE_NOTIFICATIONS는 1,000건씩 세 번 커밋해 모두 지우고 같은 targetDate로 다시 돌려도 지울 행이 없다")
  void purgesInChunks() {
    jdbc.update(
        "INSERT /*+ SET_VAR(cte_max_recursion_depth = 2500) */ INTO notification"
            + " (member_id, type, message, created_at)"
            + " WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 2500)"
            + " SELECT ?, 'GRADE_UP', '보관 기간 지남', ? FROM seq",
        memberId,
        NOTIFICATION_EXPIRED.minusDays(1));
    long kept = notification(NOTIFICATION_KEPT);

    JobExecution first = runAndWait();

    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(ids("notification")).containsExactly(kept);
    assertThat(step(first.getId()))
        .containsEntry("WRITE_COUNT", 2_500L)
        .containsEntry("COMMIT_COUNT", 3L);

    JobExecution rerun = runAndWait();

    assertThat(step(rerun.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("WRITE_COUNT", 0L);
    assertThat(ids("notification")).containsExactly(kept);
  }

  @Test
  @DisplayName(
      "[BAT-01] 지우는 묶음이 커밋하기 전에도 새 알림 INSERT, 목록과 안 읽은 수 조회, 남길 알림의 읽음 처리, 보관 기간 안의 PENDING 발송 기록의 갱신은 잠금을 기다리지 않는다")
  void purgeDoesNotBlockServiceWrites() throws Exception {
    long expired = notification(NOTIFICATION_EXPIRED);
    long kept = notification(NOTIFICATION_KEPT);
    long pending = outbox(notification(OUTBOX_KEPT), "PENDING", OUTBOX_EXPIRED);
    long sent = outbox(notification(OUTBOX_KEPT), "SENT", OUTBOX_EXPIRED);
    CountDownLatch deleted = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<Integer> purge =
          executor.submit(() ->
              new TransactionTemplate(transactionManager)
                  .execute(status -> {
                    int count = notificationService.purgeExpired(TARGET, 1_000);
                    deleted.countDown();
                    await(release);
                    return count;
                  }));
      assertThat(deleted.await(10, TimeUnit.SECONDS)).isTrue();

      try (Connection connection = dataSource.getConnection();
          Statement statement = connection.createStatement()) {
        statement.execute("SET SESSION innodb_lock_wait_timeout = 1");
        assertThat(
                statement.executeUpdate(
                    "INSERT INTO notification (member_id, type, message, created_at) VALUES ("
                        + memberId
                        + ", 'GRADE_UP', '새 알림', '2031-01-01 00:00:01')"))
            .isOne();
        assertThat(
                count(statement, "SELECT COUNT(*) FROM notification WHERE member_id = " + memberId))
            .isEqualTo(5);
        assertThat(
                count(
                    statement,
                    "SELECT COUNT(*) FROM notification WHERE member_id = "
                        + memberId
                        + " AND read_at IS NULL"))
            .isEqualTo(5);
        assertThat(
                statement.executeUpdate(
                    "UPDATE notification SET read_at = '2031-04-01 12:00:00' WHERE id = " + kept))
            .isOne();
        assertThat(
                statement.executeUpdate(
                    "UPDATE notification_outbox SET status = 'SENT' WHERE id = "
                        + pending
                        + " AND status = 'PENDING'"))
            .isOne();
      } finally {
        release.countDown();
      }
      assertThat(purge.get(10, TimeUnit.SECONDS)).isEqualTo(2);
    } finally {
      release.countDown();
      executor.shutdownNow();
    }
    assertThat(ids("notification")).doesNotContain(expired).contains(kept).hasSize(4);
    assertThat(ids("notification_outbox")).containsExactly(pending).doesNotContain(sent);
  }

  @Test
  @DisplayName("[BAT-01] 한 번 부를 때 지난 발송 기록이 몫보다 적으면 남은 몫만큼만 알림을 지워 한 트랜잭션이 몫을 넘지 않는다")
  void oneCallDeletesAtMostLimit() {
    outbox(notification(OUTBOX_KEPT), "SENT", OUTBOX_EXPIRED);
    outbox(notification(OUTBOX_KEPT), "FAILED", OUTBOX_EXPIRED);
    for (int i = 0; i < 3; i++) {
      notification(NOTIFICATION_EXPIRED);
    }

    Integer deleted =
        new TransactionTemplate(transactionManager)
            .execute(status -> notificationService.purgeExpired(TARGET, 3));

    assertThat(deleted).isEqualTo(3);
    assertThat(ids("notification_outbox")).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id = ? AND created_at = ?",
                Integer.class,
                memberId,
                NOTIFICATION_EXPIRED))
        .isEqualTo(2);
  }

  @Test
  @DisplayName(
      "[BAT-01] PURGE_NOTIFICATIONS가 둘째 묶음에서 실패하면 첫 묶음은 지워진 채 남고 Step과 Job이 FAILED이며, 같은 targetDate로 다시 실행하면 남은 행을 지우고 COMPLETED다")
  void failedChunkKeepsCommittedChunksAndRestartFinishes() {
    jdbc.update(
        "INSERT /*+ SET_VAR(cte_max_recursion_depth = 2500) */ INTO notification"
            + " (member_id, type, message, created_at)"
            + " WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 2500)"
            + " SELECT ?, 'GRADE_UP', '보관 기간 지남', ? FROM seq",
        memberId,
        NOTIFICATION_EXPIRED);
    doCallRealMethod()
        .doThrow(new DataAccessResourceFailureException("삭제 실패"))
        .when(dailyBatchTasks)
        .purgeNotifications(any(), anyInt());

    JobExecution failed = runAndWait();

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(step(failed.getId())).containsEntry("STATUS", "FAILED");
    assertThat(ids("notification")).hasSize(1_500);

    Mockito.reset(dailyBatchTasks);
    JobExecution restarted = runAndWait();

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId()))
        .containsExactly("PURGE_NOTIFICATIONS");
    assertThat(step(restarted.getId())).containsEntry("WRITE_COUNT", 1_500L);
    assertThat(ids("notification")).isEmpty();
  }

  @Test
  @DisplayName(
      "[BAT-01] [NOT-01] 회원의 모두 읽음이 보관 기간이 지난 안 읽은 알림과 남길 알림 사이에서 기다리는 동안 지우는 묶음이 돌아도 교착하지 않고 둘 다 끝난다")
  void markAllReadAndPurgeDoNotDeadlock() throws Exception {
    jdbc.update(
        "INSERT /*+ SET_VAR(cte_max_recursion_depth = 300) */ INTO notification"
            + " (member_id, type, message, read_at, created_at)"
            + " WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 300)"
            + " SELECT ?, 'GRADE_UP', '읽은 알림', ?, ? FROM seq",
        memberId,
        NOTIFICATION_KEPT.plusDays(1),
        NOTIFICATION_KEPT);
    long newerExpired = notification(NOTIFICATION_EXPIRED);
    long kept = notification(NOTIFICATION_KEPT);
    long olderExpired = notification(NOTIFICATION_EXPIRED.minusDays(30));
    jdbc.queryForList("ANALYZE TABLE notification");
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try (Connection holder = DriverManager.getConnection(jdbcUrl(), dbUsername(), dbPassword())) {
      holder.setAutoCommit(false);
      try (Statement statement = holder.createStatement()) {
        statement.executeQuery("SELECT id FROM notification WHERE id = " + kept + " FOR UPDATE");
      }
      Future<?> markAll = executor.submit(() -> notificationService.markAllRead(memberId));
      awaitLockWaits(1);
      Future<Integer> purge =
          executor.submit(() ->
              new TransactionTemplate(transactionManager)
                  .execute(status -> notificationService.purgeExpired(TARGET, 1_000)));
      awaitDoneOrLockWaits(purge, 2);
      holder.rollback();

      markAll.get(10, TimeUnit.SECONDS);
      assertThat(purge.get(10, TimeUnit.SECONDS)).isEqualTo(2);
    } finally {
      executor.shutdownNow();
    }
    assertThat(ids("notification"))
        .hasSize(301)
        .contains(kept)
        .doesNotContain(newerExpired, olderExpired);
    assertThat(
            jdbc.queryForObject(
                "SELECT read_at IS NOT NULL FROM notification WHERE id = ?", Boolean.class, kept))
        .isTrue();
  }

  private void awaitLockWaits(int count) throws InterruptedException {
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (lockWaits() < count) {
      assertThat(System.nanoTime()).isLessThan(until);
      Thread.sleep(20);
    }
  }

  private void awaitDoneOrLockWaits(Future<?> task, int count) throws InterruptedException {
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (!task.isDone() && lockWaits() < count) {
      assertThat(System.nanoTime()).isLessThan(until);
      Thread.sleep(20);
    }
  }

  private int lockWaits() {
    return root.queryForObject(
        "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  private static long count(Statement statement, String sql) throws Exception {
    try (ResultSet rs = statement.executeQuery(sql)) {
      rs.next();
      return rs.getLong(1);
    }
  }

  private JobExecution runAndWait() {
    BatchExecutionItem item = launcher.run(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).isNotNull();
    return execution;
  }

  private long notification(LocalDateTime createdAt) {
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, created_at)"
            + " VALUES (?, 'GRADE_UP', '등급이 올랐습니다', ?)",
        memberId,
        createdAt);
    return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
  }

  private long outbox(long notificationId, String status, LocalDateTime createdAt) {
    jdbc.update(
        "INSERT INTO notification_outbox (notification_id, member_id, type, status,"
            + " attempt_count, send_after, next_attempt_at, created_at)"
            + " VALUES (?, ?, 'GRADE_UP', ?, 1, ?, ?, ?)",
        notificationId,
        memberId,
        status,
        createdAt,
        createdAt,
        createdAt);
    return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
  }

  private List<Long> ids(String table) {
    return jdbc.queryForList(
        "SELECT id FROM " + table + " WHERE member_id = ? ORDER BY id", Long.class, memberId);
  }

  private Map<String, Object> step(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT, COMMIT_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'PURGE_NOTIFICATIONS'",
        executionId);
  }

  private void deleteTestRows() {
    String members = "SELECT id FROM member WHERE email LIKE 'pnb-%'";
    jdbc.update("DELETE FROM notification_outbox WHERE member_id IN (" + members + ")");
    jdbc.update("DELETE FROM notification WHERE member_id IN (" + members + ")");
    jdbc.update("DELETE FROM member WHERE email LIKE 'pnb-%'");
  }
}
