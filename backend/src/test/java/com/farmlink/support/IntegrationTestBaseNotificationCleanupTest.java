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
  @DisplayName("커밋한 테스트가 남긴 알림 행은 매 테스트 뒤 정리 메서드가 지운다")
  void cleanupDeletesCommittedNotificationRows() throws Exception {
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, job_post_id, created_at)"
            + " VALUES (5, 'JOB_CANCELED', '남은 알림', 1, NOW())");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Long.class)).isEqualTo(1L);

    deleteNotificationsLeftByCommittedTests();

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Long.class)).isZero();
    assertThat(
            IntegrationTestBase.class
                .getDeclaredMethod("deleteNotificationsLeftByCommittedTests")
                .isAnnotationPresent(AfterEach.class))
        .isTrue();
  }
}
