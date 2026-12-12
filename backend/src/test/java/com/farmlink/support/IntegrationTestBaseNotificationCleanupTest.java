package com.farmlink.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IntegrationTestBaseNotificationCleanupTest extends IntegrationTestBase {

  @Autowired JdbcTemplate jdbc;

  @Test
  @Order(1)
  @DisplayName("트랜잭션 없이 커밋한 테스트가 알림 행을 남긴다")
  void commitsNotification() {
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, job_post_id, created_at)"
            + " VALUES (5, 'JOB_CANCELED', '남은 알림', 1, NOW())");

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Long.class)).isEqualTo(1L);
  }

  @Test
  @Order(2)
  @DisplayName("커밋한 테스트가 남긴 알림 행은 다음 테스트가 시작하기 전에 지워진다")
  void nextTestSeesNoLeftoverNotification() {
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Long.class)).isZero();
  }
}
