package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import com.farmlink.notification.domain.PushResult;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import com.farmlink.notification.service.PushChannel;
import com.farmlink.notification.service.PushOutboxSender;
import com.farmlink.notification.service.PushSubscriptionService;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;

@Timeout(60)
@ExtendWith(OutputCaptureExtension.class)
class PushOutboxSenderConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
  private static final LocalDateTime T0 = LocalDateTime.of(2031, 4, 1, 9, 0, 0);
  private static final int CONCURRENCY = 4;

  @Autowired JdbcTemplate jdbc;
  @Autowired HikariDataSource dataSource;
  @Autowired NotificationOutboxMapper outboxMapper;
  @Autowired PushSubscriptionService subscriptionService;
  @Autowired PushProperties pushProperties;

  @BeforeEach
  void setUp() {
    cleanup();
    setClock(T0);
  }

  @AfterEach
  void cleanup() {
    for (String table : List.of("notification_outbox", "notification", "push_subscription")) {
      jdbc.update(
          "DELETE FROM "
              + table
              + " WHERE member_id IN (SELECT id FROM member WHERE email LIKE 'push-parallel-%')");
    }
    jdbc.update("DELETE FROM member WHERE email LIKE 'push-parallel-%'");
  }

  @Test
  @DisplayName("[NOT-04] 동시 발송 수만큼 함께 보내고 그보다 많이 보내지 않으며 보내는 동안 DB 커넥션을 쥐지 않는다")
  void sendsUpToConcurrencyWithoutHoldingConnections() {
    insertDueRows(12);
    CountDownLatch allSending = new CountDownLatch(CONCURRENCY);
    AtomicInteger inFlight = new AtomicInteger();
    AtomicInteger maxInFlight = new AtomicInteger();
    AtomicInteger activeConnections = new AtomicInteger(-1);

    sender(
            (target, message) -> {
              maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
              allSending.countDown();
              boolean together = await(allSending);
              activeConnections.compareAndSet(
                  -1, dataSource.getHikariPoolMXBean().getActiveConnections());
              inFlight.decrementAndGet();
              return together ? PushResult.sent() : PushResult.retry("동시에 보내지 않음");
            })
        .sendPending();

    assertThat(countByStatus("SENT")).isEqualTo(12);
    assertThat(maxInFlight).hasValue(CONCURRENCY);
    assertThat(activeConnections).hasValue(0);
  }

  @Test
  @DisplayName("[NOT-04] 발송기 두 개가 같은 행을 함께 처리해도 알림마다 한 번만 보낸다")
  void sendsEachNotificationOnceWithTwoSenders() throws Exception {
    insertDueRows(200);
    Map<String, Integer> sends = new ConcurrentHashMap<>();
    PushChannel channel =
        (target, message) -> {
          sends.merge(message.tag(), 1, Integer::sum);
          return PushResult.sent();
        };
    CountDownLatch start = new CountDownLatch(1);

    try (ExecutorService servers = Executors.newFixedThreadPool(2)) {
      List<Future<?>> running =
          List.of(
              servers.submit(() -> runAfter(start, sender(channel))),
              servers.submit(() -> runAfter(start, sender(channel))));
      start.countDown();
      for (Future<?> future : running) {
        future.get(30, TimeUnit.SECONDS);
      }
    }

    assertThat(sends).hasSize(200);
    assertThat(sends.values()).containsOnly(1);
    assertThat(countByStatus("SENT")).isEqualTo(200);
    assertThat(maxAttemptCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("[NOT-04] 다른 서버가 먼저 시도를 기록한 행은 읽지도 기록하지도 결과로 덮지도 않는다")
  void leavesRowClaimedByAnotherServer() {
    long outboxId = insertDueRows(1);
    assertThat(outboxMapper.findSendRow(outboxId, T0)).isNotNull();
    assertThat(outboxMapper.recordAttempt(outboxId, 1, T0.plusMinutes(1))).isEqualTo(1);

    assertThat(outboxMapper.findSendRow(outboxId, T0)).isNull();
    assertThat(outboxMapper.recordAttempt(outboxId, 1, T0.plusMinutes(1))).isZero();
    assertThat(outboxMapper.markSkipped(outboxId, 0, T0)).isZero();
    assertThat(outboxMapper.markRetry(outboxId, 0, T0, "늦은 결과")).isZero();
    assertThat(outboxMapper.markFailed(outboxId, 0, "늦은 결과")).isZero();
    assertThat(outboxMapper.markSent(outboxId, T0)).isEqualTo(1);
  }

  @Test
  @DisplayName("[NOT-04] 재시도를 함께 보내다 연속 5건이 실패하면 새 재시도 행을 꺼내지 않고 다음 주기는 1건만 확인한다")
  void stopsDispatchingAfterConsecutiveFailuresAndProbesOne() {
    insertRetryRows(40);
    AtomicInteger sends = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          sends.incrementAndGet();
          return PushResult.retry("HTTP 503");
        });

    sender.sendPending();

    int firstCycle = sends.get();
    assertThat(firstCycle).isBetween(5, 4 + CONCURRENCY);
    assertThat(countAttemptedAgain()).isEqualTo(firstCycle);

    setClock(T0.plusSeconds(30));
    sender.sendPending();

    assertThat(sends).hasValue(firstCycle + 1);
    assertThat(countAttemptedAgain()).isEqualTo(firstCycle + 1);
  }

  @Test
  @DisplayName("[NOT-04] 재시도가 멈춘 다음 주기에 1건이 성공하면 남은 재시도 행을 다시 함께 보낸다")
  void resumesConcurrencyAfterProbeSucceeds() {
    insertRetryRows(40);
    AtomicInteger sends = new AtomicInteger();
    AtomicInteger inFlight = new AtomicInteger();
    AtomicInteger maxInFlight = new AtomicInteger();
    CountDownLatch together = new CountDownLatch(CONCURRENCY);
    int[] failing = {1};
    PushOutboxSender sender =
        sender((target, message) -> {
          if (failing[0] == 1) {
            return PushResult.retry("HTTP 503");
          }
          maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
          if (sends.incrementAndGet() > 2) {
            together.countDown();
            await(together);
          }
          inFlight.decrementAndGet();
          return PushResult.sent();
        });
    sender.sendPending();
    int attempted = countAttemptedAgain();
    failing[0] = 0;
    setClock(T0.plusSeconds(30));

    sender.sendPending();

    assertThat(sends).hasValue(40 - attempted);
    assertThat(countByStatus("SENT")).isEqualTo(40 - attempted);
    assertThat(maxInFlight).hasValue(CONCURRENCY);
  }

  @Test
  @DisplayName("[NOT-04] 재시도가 연속 5건 실패로 멈춘 뒤 보내던 행이 성공해도 WARN을 남기고 다음 주기는 실패한 행을 모두 보낸다")
  void warnsWhenHaltedEvenIfInFlightRowSucceeds(CapturedOutput output) {
    insertRetryRows(7);
    AtomicInteger sends = new AtomicInteger();
    CountDownLatch lastFailures = new CountDownLatch(CONCURRENCY - 1);
    PushOutboxSender sender =
        sender((target, message) -> {
          int call = sends.incrementAndGet();
          if (call > 7) {
            return PushResult.sent();
          }
          if (call == 1) {
            Awaitility.await().until(() -> countErrors() == 6);
            return PushResult.sent();
          }
          if (call > CONCURRENCY) {
            lastFailures.countDown();
            await(lastFailures);
          }
          return PushResult.retry("HTTP 503");
        });

    sender.sendPending();

    assertThat(sends).hasValue(7);
    assertThat(countByStatus("SENT")).isEqualTo(1);
    assertThat(output.getAll()).containsOnlyOnce("일시 실패가 이어져 이번 주기의 재시도 발송을 멈춥니다");

    setClock(T0.plusMinutes(5));
    sender.sendPending();

    assertThat(sends).hasValue(13);
    assertThat(countByStatus("SENT")).isEqualTo(7);
  }

  @Test
  @DisplayName("[NOT-04] Retry-After를 받으면 그 업체로 가는 행만 시도 횟수를 쓰지 않고 그 시간 뒤로 미루며 다른 업체의 행은 보낸다")
  void pausesOnlyThatPushServiceUntilRetryAfterPasses() {
    insertDueRows(40);
    insertDueRowsOn(
        "push-parallel-moz-", 10, "https://updates.push.services.mozilla.com/wpush/v2/");
    CountDownLatch together = new CountDownLatch(CONCURRENCY);
    AtomicInteger fcmSends = new AtomicInteger();
    AtomicInteger otherSends = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          if (!target.endpoint().startsWith("https://fcm.googleapis.com/")) {
            otherSends.incrementAndGet();
            return PushResult.sent();
          }
          if (fcmSends.incrementAndGet() > CONCURRENCY) {
            return PushResult.sent();
          }
          together.countDown();
          await(together);
          return PushResult.retry("HTTP 429", Duration.ofSeconds(120));
        });

    sender.sendPending();

    assertThat(fcmSends).hasValue(CONCURRENCY);
    assertThat(otherSends).hasValue(10);
    assertThat(countAttempted()).isEqualTo(CONCURRENCY + 10);
    assertThat(
            jdbc.queryForList(
                "SELECT next_attempt_at FROM notification_outbox WHERE last_error = 'HTTP 429'",
                LocalDateTime.class))
        .hasSize(CONCURRENCY)
        .containsOnly(T0.plusSeconds(121));
    assertThat(
            jdbc.queryForList(
                "SELECT next_attempt_at FROM notification_outbox"
                    + " WHERE status = 'PENDING' AND attempt_count = 0",
                LocalDateTime.class))
        .hasSize(40 - CONCURRENCY)
        .containsOnly(T0.plusSeconds(121));

    setClock(T0.plusSeconds(120));
    sender.sendPending();
    assertThat(fcmSends).hasValue(CONCURRENCY);

    setClock(T0.plusSeconds(121));
    sender.sendPending();
    assertThat(fcmSends).hasValue(CONCURRENCY + 40);
    assertThat(countByStatus("SENT")).isEqualTo(50);
  }

  @Test
  @DisplayName("[NOT-04] 구독 하나가 쉬는 업체에 있으면 그 회원의 행은 다른 업체의 구독에도 보내지 않고 미룬다")
  void defersRowWhenAnySubscriptionIsOnPausedPushService() {
    insertDueRows(1);
    AtomicInteger sends = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          sends.incrementAndGet();
          return PushResult.retry("HTTP 429", Duration.ofSeconds(120));
        });
    sender.sendPending();
    MemberFixture.insertMany(jdbc, "push-parallel-both-", 1, "ACTIVE");
    long memberId =
        jdbc.queryForObject(
            "SELECT id FROM member WHERE email LIKE 'push-parallel-both-%'", Long.class);
    LocalDateTime later = T0.plusSeconds(30);
    jdbc.update(
        "INSERT INTO push_subscription (member_id, endpoint, p256dh, auth, created_at, updated_at)"
            + " VALUES (?, 'https://fcm.googleapis.com/fcm/send/both', 'p', 'a', ?, ?),"
            + " (?, 'https://updates.push.services.mozilla.com/wpush/v2/both', 'p', 'a', ?, ?)",
        memberId,
        later,
        later,
        memberId,
        later,
        later);
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, created_at)"
            + " VALUES (?, 'WORK_REMINDER', '내일 작업', ?)",
        memberId,
        later);
    jdbc.update(
        "INSERT INTO notification_outbox (notification_id, member_id, type, send_after,"
            + " next_attempt_at, created_at)"
            + " SELECT id, member_id, type, ?, ?, ? FROM notification WHERE member_id = ?",
        later,
        later,
        later,
        memberId);

    setClock(later);
    sender.sendPending();

    assertThat(sends).hasValue(1);
    assertThat(
            jdbc.queryForMap(
                "SELECT attempt_count, next_attempt_at FROM notification_outbox"
                    + " WHERE member_id = ?",
                memberId))
        .containsEntry("attempt_count", 0)
        .containsEntry("next_attempt_at", T0.plusSeconds(121));
  }

  @Test
  @DisplayName(
      "[NOT-04] 푸시 서비스가 계속 쉬라고 해 미룰 시각이 보낼 차례가 된 때부터 24시간이면 더 미루고, 24시간을 넘으면 보내지 않고 FAILED로 끝낸다")
  void failsRowDeferredPastOneDay() {
    insertDueRows(1);
    AtomicInteger sends = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          sends.incrementAndGet();
          return PushResult.retry("HTTP 429", Duration.ofSeconds(119));
        });
    setClock(T0.plusDays(1).minusMinutes(2));
    sender.sendPending();
    insertDueRowsOn("push-parallel-day-", 1, "https://fcm.googleapis.com/fcm/send/day-");
    insertDueRowsOn("push-parallel-late-", 1, "https://fcm.googleapis.com/fcm/send/late-");
    jdbc.update(
        "UPDATE notification_outbox SET send_after = ? WHERE member_id ="
            + " (SELECT id FROM member WHERE email LIKE 'push-parallel-late-%')",
        T0.minusSeconds(1));

    sender.sendPending();

    assertThat(sends).hasValue(1);
    assertThat(outboxOf("push-parallel-day-"))
        .containsEntry("status", "PENDING")
        .containsEntry("attempt_count", 0)
        .containsEntry("next_attempt_at", T0.plusDays(1));
    assertThat(outboxOf("push-parallel-late-"))
        .containsEntry("status", "FAILED")
        .containsEntry("attempt_count", 0)
        .containsEntry("last_error", "24시간 넘게 미뤄짐");
  }

  @Test
  @DisplayName("[NOT-04] [NOT-05] 관리자가 오래된 FAILED를 다시 보냈는데 푸시 서비스가 쉬는 중이면 FAILED가 아니라 쉬는 시간만큼 미룬다")
  void defersRowRetriedByAdminWhileHostIsPaused() {
    LocalDateTime later = T0.plusDays(20);
    setClock(later);
    insertDueRows(1);
    jdbc.update("UPDATE notification_outbox SET send_after = ?", later);
    AtomicInteger sends = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          sends.incrementAndGet();
          return PushResult.retry("HTTP 429", Duration.ofSeconds(119));
        });
    sender.sendPending();
    insertDueRowsOn("push-parallel-late-", 1, "https://fcm.googleapis.com/fcm/send/late-");
    long lateId = jdbc.queryForObject("SELECT MAX(id) FROM notification_outbox", Long.class);
    jdbc.update("UPDATE notification_outbox SET status = 'FAILED' WHERE id = ?", lateId);

    assertThat(outboxMapper.retryFailed(lateId, later)).isOne();
    sender.sendPending();

    assertThat(sends).hasValue(1);
    assertThat(outboxOf("push-parallel-late-"))
        .containsEntry("status", "PENDING")
        .containsEntry("attempt_count", 0)
        .containsEntry("next_attempt_at", later.plusSeconds(120));
  }

  @Test
  @DisplayName("[NOT-04] Retry-After가 재시도 간격보다 짧으면 재시도 간격을 지킨다")
  void keepsRetryIntervalWhenRetryAfterIsShorter() {
    insertDueRows(1);

    sender((target, message) -> PushResult.retry("HTTP 429", Duration.ofSeconds(5))).sendPending();

    assertThat(
            jdbc.queryForObject(
                "SELECT next_attempt_at FROM notification_outbox WHERE last_error = 'HTTP 429'",
                LocalDateTime.class))
        .isEqualTo(T0.plusMinutes(1));
  }

  @Test
  @DisplayName(
      "[NOT-04] 처음 보내는 알림이 아직 보내는 중이면 재시도 알림을 꺼내지 않고, 그 알림들이 실패해 5건이 되면 그 주기의 재시도를 보내지 않는다")
  void retryLaneWaitsForInFlightNewRows() {
    insertDueRows(5);
    insertDueRowsOn("push-parallel-retry-", 3, "https://fcm.googleapis.com/fcm/send/retry-");
    jdbc.update(
        "UPDATE notification_outbox SET attempt_count = 1 WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'push-parallel-retry-%')");
    CountDownLatch retrySent = new CountDownLatch(1);
    AtomicInteger newSends = new AtomicInteger();
    AtomicInteger retrySends = new AtomicInteger();

    sender(
            (target, message) -> {
              if (target.endpoint().contains("/retry-")) {
                retrySends.incrementAndGet();
                retrySent.countDown();
                return PushResult.retry("HTTP 503");
              }
              if (newSends.incrementAndGet() <= 2) {
                awaitFor(retrySent, 2);
              }
              return PushResult.retry("HTTP 503");
            })
        .sendPending();

    assertThat(newSends).hasValue(5);
    assertThat(retrySends).hasValue(0);
  }

  @Test
  @DisplayName("[NOT-04] 연속 실패가 4건을 넘어도 처음 보내는 알림은 한 건씩이 아니라 동시 발송 수만큼 함께 보낸다")
  void newRowsKeepConcurrencyAfterConsecutiveFailures() {
    int fastFailures = 2 * CONCURRENCY;
    insertDueRows(fastFailures + CONCURRENCY);
    AtomicInteger sends = new AtomicInteger();
    AtomicInteger inFlight = new AtomicInteger();
    AtomicInteger maxInFlight = new AtomicInteger();
    CountDownLatch together = new CountDownLatch(CONCURRENCY);

    sender(
            (target, message) -> {
              if (sends.incrementAndGet() <= fastFailures) {
                return PushResult.retry("HTTP 503");
              }
              maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
              together.countDown();
              await(together);
              inFlight.decrementAndGet();
              return PushResult.retry("HTTP 503");
            })
        .sendPending();

    assertThat(sends).hasValue(fastFailures + CONCURRENCY);
    assertThat(maxInFlight).hasValue(CONCURRENCY);
  }

  @Test
  @DisplayName("[NOT-04] 서버 두 대가 서로 다른 시각으로 미루면 늦은 쪽이 남는다")
  void deferKeepsLaterNextAttempt() {
    long outboxId = insertDueRows(1);

    assertThat(outboxMapper.defer(outboxId, 0, T0.plusSeconds(300))).isEqualTo(1);
    assertThat(outboxMapper.defer(outboxId, 0, T0.plusSeconds(60))).isEqualTo(1);

    assertThat(
            jdbc.queryForObject(
                "SELECT next_attempt_at FROM notification_outbox WHERE id = ?",
                LocalDateTime.class,
                outboxId))
        .isEqualTo(T0.plusSeconds(300));
  }

  @Test
  @DisplayName("[NOT-04] 함께 보내는 중에 종료가 시작되면 보내던 행의 결과만 쓰고 새 행을 꺼내지 않는다")
  void finishesInFlightRowsWhenStopped() throws Exception {
    insertDueRows(20);
    CountDownLatch sending = new CountDownLatch(CONCURRENCY);
    CountDownLatch resume = new CountDownLatch(1);
    AtomicInteger sends = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          sends.incrementAndGet();
          sending.countDown();
          await(resume);
          return PushResult.sent();
        });

    try (ExecutorService scheduler = Executors.newSingleThreadExecutor()) {
      Future<?> cycle = scheduler.submit(sender::sendPending);
      assertThat(sending.await(10, TimeUnit.SECONDS)).isTrue();
      sender.stop();
      resume.countDown();
      cycle.get(10, TimeUnit.SECONDS);
    }

    assertThat(sends).hasValue(CONCURRENCY);
    assertThat(countByStatus("SENT")).isEqualTo(CONCURRENCY);
    assertThat(countAttempted()).isEqualTo(CONCURRENCY);
  }

  @Test
  @DisplayName("[NOT-04] 스케줄러 스레드가 인터럽트되면 보내던 발송을 모두 끊고 결과를 쓰지 않는다")
  void interruptsInFlightSendsWithoutWritingResults() throws Exception {
    insertDueRows(20);
    CountDownLatch sending = new CountDownLatch(CONCURRENCY);
    CountDownLatch never = new CountDownLatch(1);
    AtomicInteger interrupted = new AtomicInteger();
    PushOutboxSender sender =
        sender((target, message) -> {
          sending.countDown();
          if (!await(never)) {
            interrupted.incrementAndGet();
          }
          return PushResult.retry("InterruptedException");
        });

    try (ExecutorService scheduler = Executors.newSingleThreadExecutor()) {
      Future<?> cycle = scheduler.submit(sender::sendPending);
      assertThat(sending.await(10, TimeUnit.SECONDS)).isTrue();
      scheduler.shutdownNow();
      cycle.get(5, TimeUnit.SECONDS);
    }

    assertThat(interrupted).hasValue(CONCURRENCY);
    assertThat(countByStatus("PENDING")).isEqualTo(20);
    assertThat(countAttempted()).isEqualTo(CONCURRENCY);
    assertThat(countErrors()).isZero();
  }

  private static Void runAfter(CountDownLatch start, PushOutboxSender sender) {
    await(start);
    sender.sendPending();
    return null;
  }

  private static boolean awaitFor(CountDownLatch latch, long seconds) {
    try {
      return latch.await(seconds, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private static boolean await(CountDownLatch latch) {
    try {
      return latch.await(10, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private PushOutboxSender sender(PushChannel channel) {
    PushProperties properties =
        new PushProperties(
            pushProperties.allowedHosts(),
            pushProperties.vapidPublicKey(),
            pushProperties.batchSendHour(),
            pushProperties.vapidPrivateKey(),
            pushProperties.vapidSubject(),
            pushProperties.retryMinutes(),
            CONCURRENCY);
    return new PushOutboxSender(outboxMapper, subscriptionService, channel, properties, clock);
  }

  private void setClock(LocalDateTime kst) {
    doReturn(kst.atZone(ZONE).toInstant()).when(clock).instant();
  }

  private long insertDueRows(int count) {
    MemberFixture.insertMany(jdbc, "push-parallel-", count, "ACTIVE");
    jdbc.update(
        "INSERT INTO push_subscription (member_id, endpoint, p256dh, auth, created_at, updated_at)"
            + " SELECT id, CONCAT('https://fcm.googleapis.com/fcm/send/parallel-', id), 'p', 'a',"
            + " ?, ? FROM member WHERE email LIKE 'push-parallel-%'",
        T0, T0);
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, created_at)"
            + " SELECT id, 'WORK_REMINDER', '내일 작업', ? FROM member"
            + " WHERE email LIKE 'push-parallel-%'",
        T0);
    jdbc.update(
        "INSERT INTO notification_outbox (notification_id, member_id, type, send_after,"
            + " next_attempt_at, created_at) SELECT id, member_id, type, ?, ?, ? FROM notification"
            + " WHERE member_id IN (SELECT id FROM member WHERE email LIKE 'push-parallel-%')"
            + " ORDER BY id",
        T0, T0, T0);
    return jdbc.queryForObject("SELECT MIN(id) FROM notification_outbox", Long.class);
  }

  private void insertRetryRows(int count) {
    insertDueRows(count);
    jdbc.update(
        "UPDATE notification_outbox SET attempt_count = 1"
            + " WHERE member_id IN (SELECT id FROM member WHERE email LIKE 'push-parallel-%')");
  }

  private void insertDueRowsOn(String emailPrefix, int count, String endpointPrefix) {
    MemberFixture.insertMany(jdbc, emailPrefix, count, "ACTIVE");
    jdbc.update(
        "INSERT INTO push_subscription (member_id, endpoint, p256dh, auth, created_at, updated_at)"
            + " SELECT id, CONCAT(?, id), 'p', 'a', ?, ? FROM member WHERE email LIKE ?",
        endpointPrefix,
        T0,
        T0,
        emailPrefix + "%");
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, created_at)"
            + " SELECT id, 'WORK_REMINDER', '내일 작업', ? FROM member WHERE email LIKE ?",
        T0,
        emailPrefix + "%");
    jdbc.update(
        "INSERT INTO notification_outbox (notification_id, member_id, type, send_after,"
            + " next_attempt_at, created_at) SELECT id, member_id, type, ?, ?, ? FROM notification"
            + " WHERE member_id IN (SELECT id FROM member WHERE email LIKE ?) ORDER BY id",
        T0,
        T0,
        T0,
        emailPrefix + "%");
  }

  private Map<String, Object> outboxOf(String emailPrefix) {
    return jdbc.queryForMap(
        "SELECT status, attempt_count, next_attempt_at, last_error FROM notification_outbox"
            + " WHERE member_id = (SELECT id FROM member WHERE email LIKE ?)",
        emailPrefix + "%");
  }

  private int countAttemptedAgain() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification_outbox WHERE attempt_count > 1", Integer.class);
  }

  private int countByStatus(String status) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification_outbox WHERE status = ?", Integer.class, status);
  }

  private int countErrors() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification_outbox WHERE last_error IS NOT NULL", Integer.class);
  }

  private int countAttempted() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification_outbox WHERE attempt_count > 0", Integer.class);
  }

  private int maxAttemptCount() {
    return jdbc.queryForObject("SELECT MAX(attempt_count) FROM notification_outbox", Integer.class);
  }
}
