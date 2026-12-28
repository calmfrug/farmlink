package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doReturn;

import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class NotificationDedupeConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final long MEMBER_ID = 950_001L;
  private static final String KEY = "CONCURRENCY:WORK_REMINDER:950001:2031-04-02";

  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  private final JdbcTemplate root =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), "root", dbPassword()));

  @Test
  @DisplayName(
      "[NOT-06] 한 트랜잭션이 같은 dedupe_key를 넣고 커밋하기 전에 다른 트랜잭션이 같은 키가 든 묶음을 notifyEach하면 앞쪽 커밋 뒤 뒤쪽은 그 키만 빼고 나머지를 넣으며 중복 알림과 발송 대기 없는 외부 알림이 0건이다")
  void concurrentNotifyEachWithSameKeySkipsCommittedKeyOnRetry() throws Exception {
    doReturn(FIXED.instant()).when(clock).instant();
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    String firstOtherKey = KEY + ":a";
    String secondOtherKey = KEY + ":b";
    CountDownLatch firstInserted = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    CountDownLatch secondStarted = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<Boolean> first =
          executor.submit(() -> {
            tx.executeWithoutResult(status -> {
              notificationService.notifyEach(
                  NotificationType.WORK_REMINDER,
                  List.of(
                      new NotificationDraft(
                          MEMBER_ID, 10L, 21L, "제목", Map.of("workDate", "4/2"), firstOtherKey),
                      new NotificationDraft(
                          MEMBER_ID, 10L, 20L, "제목", Map.of("workDate", "4/2"), KEY)));
              firstInserted.countDown();
              await(releaseFirst);
            });
            return true;
          });
      assertThat(firstInserted.await(30, TimeUnit.SECONDS)).isTrue();
      Future<Boolean> second =
          executor.submit(() -> {
            secondStarted.countDown();
            tx.executeWithoutResult(status ->
                notificationService.notifyEach(
                    NotificationType.WORK_REMINDER,
                    List.of(
                        new NotificationDraft(
                            MEMBER_ID, 10L, 22L, "제목", Map.of("workDate", "4/2"), secondOtherKey),
                        new NotificationDraft(
                            MEMBER_ID, 10L, 20L, "제목", Map.of("workDate", "4/2"), KEY))));
            return true;
          });
      assertThat(secondStarted.await(30, TimeUnit.SECONDS)).isTrue();
      org.awaitility.Awaitility.await()
          .atMost(java.time.Duration.ofSeconds(30))
          .pollInterval(java.time.Duration.ofMillis(20))
          .until(() -> lockWaits() > 0);
      releaseFirst.countDown();

      assertThat(first.get(30, TimeUnit.SECONDS)).isTrue();
      assertThat(second.get(30, TimeUnit.SECONDS)).isTrue();

      assertThat(
              jdbc.queryForMap(
                  "SELECT COUNT(*) AS count, MAX(created_at) AS created_at FROM notification"
                      + " WHERE dedupe_key = ?",
                  KEY))
          .containsEntry("count", 1L)
          .containsEntry("created_at", LocalDateTime.of(2031, 4, 1, 12, 0, 0));
      assertThat(
              jdbc.queryForList(
                  "SELECT dedupe_key FROM notification WHERE member_id = ? GROUP BY dedupe_key"
                      + " HAVING COUNT(*) > 1",
                  String.class,
                  MEMBER_ID))
          .isEmpty();
      List<String> stored =
          jdbc.queryForList(
              "SELECT dedupe_key FROM notification WHERE member_id = ? ORDER BY dedupe_key",
              String.class,
              MEMBER_ID);
      assertThat(stored).containsExactlyInAnyOrder(KEY, firstOtherKey, secondOtherKey);
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification WHERE member_id = ?",
                  Integer.class,
                  MEMBER_ID))
          .isEqualTo(3);
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification_outbox o"
                      + " JOIN notification n ON n.id = o.notification_id"
                      + " WHERE n.member_id = ?",
                  Integer.class,
                  MEMBER_ID))
          .isEqualTo(3);
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification_outbox o"
                      + " JOIN notification n ON n.id = o.notification_id"
                      + " WHERE n.member_id = ?"
                      + " AND (o.member_id <> n.member_id OR o.type <> n.type)",
                  Integer.class,
                  MEMBER_ID))
          .isZero();
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification n LEFT JOIN notification_outbox o"
                      + " ON o.notification_id = n.id WHERE n.member_id = ? AND o.id IS NULL",
                  Integer.class,
                  MEMBER_ID))
          .isZero();
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(DISTINCT o.notification_id) FROM notification_outbox o"
                      + " JOIN notification n ON n.id = o.notification_id"
                      + " WHERE n.member_id = ?",
                  Integer.class,
                  MEMBER_ID))
          .isEqualTo(3);
    } finally {
      releaseFirst.countDown();
      executor.shutdownNow();
      executor.awaitTermination(30, TimeUnit.SECONDS);
      jdbc.update("DELETE FROM notification_outbox WHERE member_id = ?", MEMBER_ID);
      jdbc.update("DELETE FROM notification WHERE member_id = ?", MEMBER_ID);
      Mockito.reset(spiedNotificationService());
    }
  }

  @Test
  @DisplayName(
      "[NOT-02] dedupe_key 인덱스에서 가장 작은 키로 notifyEach한 트랜잭션이 커밋하지 않은 동안에도 일반 notify(키 NULL)는 기다리지 않고 커밋된다")
  void ordinaryNotifyDoesNotWaitForKeySmallestInIndex() throws Exception {
    ordinaryNotifyDoesNotWait("AUTO_ATTENDANCE_SOON:950102", 950_102L);
  }

  @Test
  @DisplayName(
      "[NOT-02] 더 작은 키가 이미 커밋된 상태에서 notifyEach 트랜잭션이 커밋하지 않은 동안 일반 notify(키 NULL)는 기다리지 않고 커밋된다")
  void ordinaryNotifyDoesNotWaitForUncommittedKeyedNotifyEach() throws Exception {
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, dedupe_key, created_at)"
            + " VALUES (950104, 'AUTO_ATTENDANCE_SOON', '기존 알림', 'AUTO_ATTENDANCE_SOON:1', NOW())");
    ordinaryNotifyDoesNotWait("AUTO_ATTENDANCE_SOON:950103", 950_103L);
  }

  @ParameterizedTest
  @ValueSource(strings = {"!:950105:1", "!:950105:4"})
  @DisplayName(
      "[NOT-02] 인덱스에서 가장 작은 키가 이미 있어 notifyEach가 그 키를 빼고 다시 넣은 트랜잭션이 커밋하지 않은 동안에도 일반 notify(키 NULL)는 기다리지 않고 커밋되며 묶음의 나머지 알림과 발송 대기는 모두 남는다")
  void ordinaryNotifyDoesNotWaitForNotifyEachThatMetDuplicateSmallestKey(String existingKey)
      throws Exception {
    long memberId = 950_105L;
    List<String> keys = List.of("!:950105:1", "!:950105:2", "!:950105:3", "!:950105:4");
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, dedupe_key, created_at)"
            + " VALUES (?, 'JOB_CANCELED', '먼저 있던 일반 알림', NULL, NOW()),"
            + " (?, 'AUTO_ATTENDANCE_SOON', '기존 알림', ?, NOW())",
        memberId,
        memberId,
        existingKey);
    assertThat(jdbc.queryForObject("SELECT MIN(dedupe_key) FROM notification", String.class))
        .isEqualTo(existingKey);
    doReturn(FIXED.instant()).when(clock).instant();
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch inserted = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<?> first =
          executor.submit(() ->
              tx.executeWithoutResult(status -> {
                notificationService.notifyEach(
                    NotificationType.AUTO_ATTENDANCE_SOON,
                    keys.stream()
                        .map(key -> new NotificationDraft(memberId, 10L, 20L, "제목", key))
                        .toList());
                inserted.countDown();
                await(releaseFirst);
              }));
      assertThat(inserted.await(30, TimeUnit.SECONDS)).isTrue();
      Future<?> second =
          executor.submit(() ->
              tx.executeWithoutResult(status ->
                  notificationService.notify(
                      memberId, NotificationType.JOB_CANCELED, 11L, null, "일반 알림")));

      assertThatCode(() -> second.get(10, TimeUnit.SECONDS)).doesNotThrowAnyException();
      releaseFirst.countDown();
      first.get(30, TimeUnit.SECONDS);

      assertThat(
              jdbc.queryForList(
                  "SELECT dedupe_key FROM notification"
                      + " WHERE member_id = ? AND dedupe_key IS NOT NULL",
                  String.class,
                  memberId))
          .containsExactlyInAnyOrderElementsOf(keys);
      List<String> sentKeys = new ArrayList<>(keys);
      sentKeys.remove(existingKey);
      sentKeys.add(null);
      assertThat(
              jdbc.queryForList(
                  "SELECT n.dedupe_key FROM notification_outbox o"
                      + " JOIN notification n ON n.id = o.notification_id"
                      + " WHERE n.member_id = ?",
                  String.class,
                  memberId))
          .containsExactlyInAnyOrderElementsOf(sentKeys);
    } finally {
      releaseFirst.countDown();
      executor.shutdownNow();
      executor.awaitTermination(30, TimeUnit.SECONDS);
      jdbc.update("DELETE FROM notification_outbox WHERE member_id = ?", memberId);
      jdbc.update("DELETE FROM notification WHERE member_id = ?", memberId);
      Mockito.reset(spiedNotificationService());
    }
  }

  private void ordinaryNotifyDoesNotWait(String key, long memberId) throws Exception {
    doReturn(FIXED.instant()).when(clock).instant();
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch inserted = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    CountDownLatch startSecond = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<?> first =
          executor.submit(() ->
              tx.execute(status -> {
                notificationService.notifyEach(
                    NotificationType.AUTO_ATTENDANCE_SOON,
                    List.of(
                        new NotificationDraft(memberId, 10L, 20L, "제목", key),
                        new NotificationDraft(memberId, 10L, 21L, "제목", key + ":2"),
                        new NotificationDraft(memberId, 10L, 22L, "제목", key + ":3")));
                inserted.countDown();
                await(releaseFirst);
                return null;
              }));
      assertThat(inserted.await(30, TimeUnit.SECONDS)).isTrue();
      Future<?> second =
          executor.submit(() -> {
            await(startSecond);
            return tx.execute(status -> {
              notificationService.notify(
                  memberId, NotificationType.JOB_CANCELED, 11L, null, "일반 알림");
              return null;
            });
          });
      startSecond.countDown();

      try {
        second.get(5, TimeUnit.SECONDS);
      } finally {
        releaseFirst.countDown();
      }
      first.get(30, TimeUnit.SECONDS);

      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification WHERE member_id = ? AND dedupe_key IS NOT NULL",
                  Integer.class,
                  memberId))
          .isEqualTo(3);
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification WHERE member_id = ? AND dedupe_key IS NULL",
                  Integer.class,
                  memberId))
          .isEqualTo(1);
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification_outbox o"
                      + " JOIN notification n ON n.id = o.notification_id"
                      + " WHERE n.member_id = ?",
                  Integer.class,
                  memberId))
          .isEqualTo(4);
    } finally {
      releaseFirst.countDown();
      startSecond.countDown();
      executor.shutdownNow();
      executor.awaitTermination(30, TimeUnit.SECONDS);
      jdbc.update("DELETE FROM notification_outbox WHERE member_id = ?", memberId);
      jdbc.update("DELETE FROM notification WHERE member_id = ?", memberId);
      Mockito.reset(spiedNotificationService());
    }
  }

  private int lockWaits() {
    return root.queryForObject(
        "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(30, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  private NotificationService spiedNotificationService() {
    return AopTestUtils.getUltimateTargetObject(notificationService);
  }
}
