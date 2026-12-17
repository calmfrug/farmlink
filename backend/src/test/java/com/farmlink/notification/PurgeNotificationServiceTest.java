package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.notification.service.NotificationService;
import com.farmlink.notification.service.PushSubscriptionService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class PurgeNotificationServiceTest extends IntegrationTestBase {

  private static final LocalDateTime NOW = LocalDateTime.of(2027, 2, 1, 9, 0);

  @Autowired PushSubscriptionService pushService;
  @Autowired NotificationService notificationService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName("[PRV-04] deleteOf는 그 회원의 푸시 구독·알림·수신 설정만 지우고 다른 회원의 행과 notification_outbox는 그대로다")
  void deleteOfRemovesOnlyMemberRows() {
    long target =
        MemberFixture.insert(jdbc, encoder, "purge-noti-target@farm.com", "USER", "WITHDRAWN");
    long other = MemberFixture.insert(jdbc, encoder, "purge-noti-other@farm.com", "USER", "ACTIVE");
    for (int i = 0; i < 2; i++) {
      subscription(target, "https://fcm.googleapis.com/purge-target-" + i);
      subscription(other, "https://fcm.googleapis.com/purge-other-" + i);
    }
    for (int i = 0; i < 3; i++) {
      notification(target);
      notification(other);
    }
    setting(target);
    setting(other);
    jdbc.update(
        "INSERT INTO notification_outbox (notification_id, member_id, type, send_after,"
            + " next_attempt_at, created_at) VALUES (999999, ?, 'JOB_HIDDEN', ?, ?, ?)",
        target,
        NOW,
        NOW,
        NOW);

    pushService.deleteOf(target);
    notificationService.deleteOf(target);

    assertThat(count("push_subscription", target)).isZero();
    assertThat(count("push_subscription", other)).isEqualTo(2);
    assertThat(count("notification", target)).isZero();
    assertThat(count("notification", other)).isEqualTo(3);
    assertThat(count("notification_setting", target)).isZero();
    assertThat(count("notification_setting", other)).isEqualTo(1);
    assertThat(count("notification_outbox", target)).isEqualTo(1);
  }

  private void subscription(long memberId, String endpoint) {
    jdbc.update(
        "INSERT INTO push_subscription (member_id, endpoint, p256dh, auth, created_at, updated_at)"
            + " VALUES (?, ?, 'p256dh', 'auth', ?, ?)",
        memberId,
        endpoint,
        NOW,
        NOW);
  }

  private void notification(long memberId) {
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, job_post_id, created_at)"
            + " VALUES (?, 'JOB_HIDDEN', '메시지', 1, ?)",
        memberId,
        NOW);
  }

  private void setting(long memberId) {
    jdbc.update(
        "INSERT INTO notification_setting (member_id, push_enabled, updated_at)"
            + " VALUES (?, TRUE, ?)",
        memberId,
        NOW);
  }

  private int count(String table, long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM " + table + " WHERE member_id = ?", Integer.class, memberId);
  }
}
