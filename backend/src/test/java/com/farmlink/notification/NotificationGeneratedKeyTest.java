package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class NotificationGeneratedKeyTest extends SpyBeansIntegrationTestBase {

  private static final int RUNS = 5;
  private static final int PER_RUN = 600;
  private static final long RANGE_SIZE = 10_000L;
  private static final long FIRST_RANGE = 960_000L;
  private static final long SECOND_RANGE = 970_000L;

  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName(
      "[NOT-06] InnoDB 생성 키 모드가 2이고 증가 간격이 1이며 두 트랜잭션이 500건 이상씩 동시에 넣어도 발송 대기 행의 회원과 종류가 짝지은 알림과 같고 외부 알림 수와 발송 대기 수가 같다")
  void concurrentBatchesKeepGeneratedKeysMatchedToOutbox() throws Exception {
    assertThat(jdbc.queryForObject("SELECT @@innodb_autoinc_lock_mode", Integer.class))
        .isEqualTo(2);
    assertThat(jdbc.queryForObject("SELECT @@auto_increment_increment", Integer.class))
        .isEqualTo(1);

    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CyclicBarrier insertBarrier = new CyclicBarrier(2);
    doAnswer(
            invocation -> {
              Mockito.mockingDetails(notificationMapper)
                  .getMockCreationSettings()
                  .getDefaultAnswer()
                  .answer(invocation);
              awaitBarrier(insertBarrier);
              return null;
            })
        .when(notificationMapper)
        .insert(any());
    CountDownLatch start = new CountDownLatch(1);
    CyclicBarrier barrier = new CyclicBarrier(2);
    List<Future<?>> futures = new ArrayList<>();
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      for (int thread = 0; thread < 2; thread++) {
        int threadIndex = thread;
        long base = thread == 0 ? FIRST_RANGE : SECOND_RANGE;
        futures.add(
            executor.submit(() -> {
              assertThat(start.await(30, TimeUnit.SECONDS)).isTrue();
              for (int run = 0; run < RUNS; run++) {
                int runIndex = run;
                long runBase = base + (long) run * PER_RUN;
                List<NotificationDraft> drafts =
                    IntStream.range(0, PER_RUN)
                        .mapToObj(i ->
                            new NotificationDraft(
                                runBase + i,
                                10L,
                                runBase + i,
                                "생성 키 측정 공고",
                                Map.of("workDate", "4/2"),
                                "GENKEY:" + threadIndex + ":" + runIndex + ":" + i))
                        .toList();
                tx.executeWithoutResult(status -> {
                  awaitBarrier(barrier);
                  notificationService.notifyEach(NotificationType.WORK_REMINDER, drafts);
                });
              }
              return null;
            }));
      }
      start.countDown();
      for (Future<?> future : futures) {
        future.get(120, TimeUnit.SECONDS);
      }

      long expected = 2L * RUNS * PER_RUN;
      assertThat(notificationCount()).isEqualTo(expected);
      assertThat(outboxCount()).isEqualTo(expected);
      assertThat(mismatchedOutboxCount()).isZero();
      assertThat(distinctOutboxNotificationCount()).isEqualTo(expected);
      assertThat(threadChangesInNotificationIdOrder()).isGreaterThanOrEqualTo(2);
      for (int run = 0; run < RUNS; run++) {
        assertThat(threadChangesInNotificationIdOrder(run)).isGreaterThanOrEqualTo(2);
      }
    } finally {
      executor.shutdownNow();
      executor.awaitTermination(30, TimeUnit.SECONDS);
      jdbc.update(
          "DELETE o FROM notification_outbox o JOIN notification n ON n.id = o.notification_id"
              + " WHERE n.member_id >= ? AND n.member_id < ?",
          FIRST_RANGE,
          SECOND_RANGE + RANGE_SIZE);
      jdbc.update(
          "DELETE FROM notification WHERE member_id >= ? AND member_id < ?",
          FIRST_RANGE,
          SECOND_RANGE + RANGE_SIZE);
      Mockito.reset(notificationMapper);
    }
  }

  private static void awaitBarrier(CyclicBarrier barrier) {
    try {
      barrier.await(30, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    } catch (BrokenBarrierException | TimeoutException e) {
      throw new IllegalStateException(e);
    }
  }

  private int threadChangesInNotificationIdOrder() {
    List<Long> memberIds =
        jdbc.queryForList(
            "SELECT member_id FROM notification WHERE member_id >= ? AND member_id < ? ORDER BY id",
            Long.class,
            FIRST_RANGE,
            SECOND_RANGE + RANGE_SIZE);
    return threadChanges(memberIds);
  }

  private int threadChangesInNotificationIdOrder(int run) {
    long firstBase = FIRST_RANGE + (long) run * PER_RUN;
    long secondBase = SECOND_RANGE + (long) run * PER_RUN;
    List<Long> memberIds =
        jdbc.queryForList(
            "SELECT member_id FROM notification WHERE (member_id >= ? AND member_id < ?)"
                + " OR (member_id >= ? AND member_id < ?) ORDER BY id",
            Long.class,
            firstBase,
            firstBase + PER_RUN,
            secondBase,
            secondBase + PER_RUN);
    return threadChanges(memberIds);
  }

  private static int threadChanges(List<Long> memberIds) {
    int changes = 0;
    Integer previous = null;
    for (Long memberId : memberIds) {
      int thread = memberId < SECOND_RANGE ? 0 : 1;
      if (previous != null && previous != thread) {
        changes++;
      }
      previous = thread;
    }
    return changes;
  }

  private long notificationCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE member_id >= ? AND member_id < ?",
        Long.class,
        FIRST_RANGE,
        SECOND_RANGE + RANGE_SIZE);
  }

  private long outboxCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification_outbox o JOIN notification n ON n.id = o.notification_id"
            + " WHERE n.member_id >= ? AND n.member_id < ?",
        Long.class,
        FIRST_RANGE,
        SECOND_RANGE + RANGE_SIZE);
  }

  private long mismatchedOutboxCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification_outbox o JOIN notification n ON n.id = o.notification_id"
            + " WHERE n.member_id >= ? AND n.member_id < ?"
            + " AND (o.member_id <> n.member_id OR o.type <> n.type)",
        Long.class,
        FIRST_RANGE,
        SECOND_RANGE + RANGE_SIZE);
  }

  private long distinctOutboxNotificationCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(DISTINCT o.notification_id) FROM notification_outbox o"
            + " JOIN notification n ON n.id = o.notification_id"
            + " WHERE n.member_id >= ? AND n.member_id < ?",
        Long.class,
        FIRST_RANGE,
        SECOND_RANGE + RANGE_SIZE);
  }
}
