package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;

import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class NotificationRetryDuplicateTest extends SpyBeansIntegrationTestBase {

  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;

  @Test
  @DisplayName("[NOT-02] notifyEach는 다시 넣기에서도 중복이 나면 예외를 던지고 그 트랜잭션의 앞 묶음 알림과 outbox도 남지 않는다")
  void notifyEachPropagatesSecondDuplicateAndRollsBackWholeTransaction() {
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, dedupe_key, created_at)"
            + " VALUES (879999, 'AUTO_ATTENDANCE_SOON', '기존 알림', 'AUTO_ATTENDANCE_SOON:870501', NOW())");
    doReturn(List.of()).when(notificationMapper).findExistingDedupeKeys(any());
    List<NotificationDraft> drafts =
        IntStream.rangeClosed(1, 501)
            .mapToObj(i ->
                new NotificationDraft(
                    870_000L + i, 1L, 880_000L + i, "공고", "AUTO_ATTENDANCE_SOON:" + (870_000L + i)))
            .toList();
    try {
      assertThatThrownBy(() ->
              new TransactionTemplate(transactionManager)
                  .executeWithoutResult(status ->
                      notificationService.notifyEach(
                          NotificationType.AUTO_ATTENDANCE_SOON, drafts)))
          .isInstanceOf(DuplicateKeyException.class);

      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification WHERE member_id BETWEEN 870001 AND 870501",
                  Long.class))
          .isZero();
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification_outbox WHERE member_id BETWEEN 870001 AND 870501",
                  Long.class))
          .isZero();
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification WHERE dedupe_key = 'AUTO_ATTENDANCE_SOON:870501'",
                  Long.class))
          .isEqualTo(1L);
    } finally {
      Mockito.reset(notificationMapper);
      jdbc.update("DELETE FROM notification_outbox WHERE member_id BETWEEN 870001 AND 870501");
      jdbc.update("DELETE FROM notification WHERE member_id BETWEEN 870001 AND 870501");
      jdbc.update("DELETE FROM notification WHERE member_id = 879999");
    }
  }
}
