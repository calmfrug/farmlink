package com.farmlink.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class IntegrationTestBaseNotificationCleanupTest extends IntegrationTestBase {

  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("커밋한 테스트가 남긴 알림과 outbox, 관리자 접근 기록 행은 매 테스트 뒤 정리 메서드가 지운다")
  void cleanupDeletesCommittedRows() throws Exception {
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, job_post_id, created_at)"
            + " VALUES (5, 'JOB_CANCELED', '남은 알림', 1, NOW())");
    jdbc.update(
        "INSERT INTO notification_outbox (notification_id, member_id, type, send_after,"
            + " next_attempt_at, created_at)"
            + " VALUES (99, 5, 'JOB_CANCELED', NOW(), NOW(), NOW())");
    jdbc.update(
        "INSERT INTO admin_access_log (admin_id, action, target_member_id, summary, created_at)"
            + " VALUES (5, 'MEMBER_VIEW', 7, NULL, NOW())");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Long.class)).isEqualTo(1L);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox", Long.class))
        .isEqualTo(1L);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Long.class))
        .isEqualTo(1L);

    deleteRowsLeftByCommittedTests();

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox", Long.class))
        .isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Long.class)).isZero();
    assertThat(
            IntegrationTestBase.class
                .getDeclaredMethod("deleteRowsLeftByCommittedTests")
                .isAnnotationPresent(AfterEach.class))
        .isTrue();
  }
}
