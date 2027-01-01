package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import com.farmlink.notification.domain.NotificationType;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class NotificationOutboxServiceTest extends SpyBeansIntegrationTestBase {

  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("[NOT-04] 고정 Clock이 00:10일 때 일 배치 종류 알림의 send_after는 그날 09:00이고 사람이 일으킨 사건은 지금이다")
  void sendAfterAtEarlyMorningIsNineForBatchTypesAndNowForPersonEvents() {
    doReturn(Instant.parse("2031-03-31T15:10:00Z")).when(clock).instant();

    notificationService.notify(701L, NotificationType.AUTO_ATTENDANCE_SOON, 10L, 20L, "제목");
    notificationService.notify(702L, NotificationType.APPLICATION_EXPIRED, 10L, 20L, "제목");
    notificationService.notify(703L, NotificationType.APPLICATION_ACCEPTED, 10L, 20L, "제목");
    notificationService.notify(
        704L, NotificationType.APPLICATION_RECRUITING_CLOSED, 10L, 20L, "제목");

    assertOutboxSchedule(
        701L, LocalDateTime.of(2031, 4, 1, 9, 0), LocalDateTime.of(2031, 4, 1, 0, 10));
    assertOutboxSchedule(
        702L, LocalDateTime.of(2031, 4, 1, 9, 0), LocalDateTime.of(2031, 4, 1, 0, 10));
    assertOutboxSchedule(
        703L, LocalDateTime.of(2031, 4, 1, 0, 10), LocalDateTime.of(2031, 4, 1, 0, 10));
    assertOutboxSchedule(
        704L, LocalDateTime.of(2031, 4, 1, 9, 0), LocalDateTime.of(2031, 4, 1, 0, 10));
    assertThat(
            jdbc.queryForList(
                "SELECT created_at FROM notification WHERE member_id IN (701, 702, 703, 704)",
                LocalDateTime.class))
        .containsOnly(LocalDateTime.of(2031, 4, 1, 0, 10));
  }

  @Test
  @DisplayName("[NOT-04] 고정 Clock이 10:00일 때 일 배치 종류와 사람이 일으킨 사건 모두 send_after가 지금이다")
  void sendAfterAtTenIsNowForEveryType() {
    doReturn(Instant.parse("2031-04-01T01:00:00Z")).when(clock).instant();

    notificationService.notify(711L, NotificationType.AUTO_ATTENDANCE_SOON, 10L, 20L, "제목");
    notificationService.notify(712L, NotificationType.APPLICATION_EXPIRED, 10L, 20L, "제목");
    notificationService.notify(713L, NotificationType.APPLICATION_ACCEPTED, 10L, 20L, "제목");
    notificationService.notify(
        714L, NotificationType.APPLICATION_RECRUITING_CLOSED, 10L, 20L, "제목");

    assertOutboxSchedule(
        711L, LocalDateTime.of(2031, 4, 1, 10, 0), LocalDateTime.of(2031, 4, 1, 10, 0));
    assertOutboxSchedule(
        712L, LocalDateTime.of(2031, 4, 1, 10, 0), LocalDateTime.of(2031, 4, 1, 10, 0));
    assertOutboxSchedule(
        713L, LocalDateTime.of(2031, 4, 1, 10, 0), LocalDateTime.of(2031, 4, 1, 10, 0));
    assertOutboxSchedule(
        714L, LocalDateTime.of(2031, 4, 1, 10, 0), LocalDateTime.of(2031, 4, 1, 10, 0));
  }

  @Test
  @DisplayName("[NOT-04] 외부 종류 알림을 만들고 알림 행을 지워도 outbox의 member_id와 type은 알림과 같은 값으로 남아 있다")
  void outboxCopiesMemberAndTypeAfterNotificationIsDeleted() {
    doReturn(Instant.parse("2031-04-01T03:00:00Z")).when(clock).instant();
    notificationService.notify(731L, NotificationType.APPLICATION_ACCEPTED, 10L, 20L, "제목");

    Map<String, Object> notification =
        jdbc.queryForMap("SELECT id, member_id, type FROM notification WHERE member_id = 731");
    jdbc.update("DELETE FROM notification WHERE id = ?", notification.get("id"));

    Map<String, Object> outbox =
        jdbc.queryForMap(
            "SELECT notification_id, member_id, type FROM notification_outbox"
                + " WHERE notification_id = ?",
            notification.get("id"));
    assertThat(outbox)
        .containsEntry("member_id", notification.get("member_id"))
        .containsEntry("type", notification.get("type"));
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE id = ?",
                Integer.class,
                notification.get("id")))
        .isZero();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "APPLICATION_RECEIVED",
        "APPLICATION_ACCEPTED",
        "APPLICATION_REJECTED",
        "APPLICATION_CANCELED_BY_WORKER",
        "APPLICATION_CANCELED_BY_POSTER",
        "JOB_CANCELED",
        "JOB_HIDDEN",
        "JOB_HIDDEN_TO_WORKER",
        "SETTLEMENT_PAID",
        "ATTENDANCE_NO_SHOW",
        "ATTENDANCE_DISPUTED",
        "DISPUTE_RESULT_TO_POSTER",
        "DISPUTE_RESULT_TO_WORKER",
        "OFFER_RECEIVED",
        "OFFER_ACCEPTED",
        "BACKFILL_ACCEPTED_TO_WORKER",
        "APPLICATION_EXPIRED",
        "AUTO_ATTENDANCE_SOON",
        "WORK_REMINDER"
      })
  @DisplayName("[NOT-04] 외부로 보내는 19개 종류는 모두 outbox의 type 컬럼에 저장된다")
  void everyExternalTypeIsStoredInOutbox(String typeName) {
    doReturn(Instant.parse("2031-04-01T03:00:00Z")).when(clock).instant();
    NotificationType type = NotificationType.valueOf(typeName);

    notificationService.notify(777L, type, 10L, 20L, "제목");

    List<String> types =
        jdbc.queryForList(
            "SELECT type FROM notification_outbox WHERE member_id = ?", String.class, 777L);
    assertThat(types).containsExactly(typeName);
  }

  private void assertOutboxSchedule(
      long memberId, LocalDateTime sendAfter, LocalDateTime createdAt) {
    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT send_after, next_attempt_at, created_at FROM notification_outbox"
                + " WHERE member_id = ?",
            memberId);
    assertThat(row)
        .containsEntry("send_after", sendAfter)
        .containsEntry("next_attempt_at", sendAfter)
        .containsEntry("created_at", createdAt);
  }
}
