package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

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
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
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

  @Test
  @DisplayName(
      "[NOT-06] 같은 dedupe_key로 동시에 두 번 notifyOnce하면 알림이 한 행이고 하나만 true, 하나는 false를 돌려주며 outbox도 한 행이다")
  void concurrentNotifyOnceCreatesOneRow() throws Exception {
    doReturn(FIXED.instant()).when(clock).instant();
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<Boolean>> futures = new ArrayList<>();
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      for (int i = 0; i < 2; i++) {
        futures.add(
            executor.submit(() -> {
              start.await(30, TimeUnit.SECONDS);
              return tx.execute(status ->
                  notificationService.notifyOnce(
                      MEMBER_ID,
                      NotificationType.WORK_REMINDER,
                      10L,
                      20L,
                      "제목",
                      Map.of("workDate", "4/2"),
                      KEY));
            }));
      }
      start.countDown();

      List<Boolean> outcomes = new ArrayList<>();
      for (Future<Boolean> future : futures) {
        outcomes.add(future.get(30, TimeUnit.SECONDS));
      }

      assertThat(outcomes).containsExactlyInAnyOrder(true, false);
      assertThat(
              jdbc.queryForMap(
                  "SELECT COUNT(*) AS count, MAX(created_at) AS created_at FROM notification"
                      + " WHERE dedupe_key = ?",
                  KEY))
          .containsEntry("count", 1L)
          .containsEntry("created_at", LocalDateTime.of(2031, 4, 1, 12, 0, 0));
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification_outbox WHERE member_id = ?",
                  Integer.class,
                  MEMBER_ID))
          .isEqualTo(1);
    } finally {
      executor.shutdownNow();
      jdbc.update("DELETE FROM notification_outbox WHERE member_id = ?", MEMBER_ID);
      jdbc.update("DELETE FROM notification WHERE dedupe_key = ?", KEY);
      Mockito.reset(spiedNotificationService());
    }
  }

  private NotificationService spiedNotificationService() {
    return AopTestUtils.getUltimateTargetObject(notificationService);
  }
}
