package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MapperQuery;
import com.farmlink.support.MemberFixture;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.Map;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class NotificationRetentionRowsReadTest extends IntegrationTestBase {

  private static final LocalDateTime KEPT_FROM = LocalDateTime.of(2031, 1, 1, 0, 0);
  private static final int LIMIT = 1_000;
  private static final long NOTIFICATION_READ_LIMIT = 2_000L;
  private static final long OUTBOX_READ_LIMIT = 2_000L;

  @Autowired JdbcTemplate jdbc;
  @Autowired SqlSessionFactory sqlSessionFactory;
  @Autowired DataSource dataSource;

  private long memberId;

  @BeforeEach
  void setUp() {
    tearDown();
    MemberFixture.insertMany(jdbc, "retention-read-", 1, "ACTIVE");
    memberId =
        jdbc.queryForObject(
            "SELECT id FROM member WHERE email LIKE 'retention-read-%'", Long.class);
    insertNotifications(1_200, KEPT_FROM.minusDays(1));
    insertNotifications(10_000, KEPT_FROM.plusDays(1));
    insertOutbox(50, "PENDING", KEPT_FROM.minusDays(1));
    insertOutbox(1_200, "SENT", KEPT_FROM.minusDays(1));
    insertOutbox(10_000, "SENT", KEPT_FROM.plusDays(1));
    jdbc.queryForList("ANALYZE TABLE notification, notification_outbox");
  }

  @AfterEach
  void tearDown() {
    jdbc.update("DELETE FROM notification_outbox");
    jdbc.update(
        "DELETE FROM notification WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'retention-read-%')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'retention-read-%'");
  }

  @Test
  @DisplayName("[BAT-01] 보관 기간이 지난 알림 1,200건과 남길 알림 1만 건에서 지울 알림 조회는 1,000건을 돌려주고 상한까지만 읽는다")
  void expiredNotificationsReadWithinBound() throws Exception {
    MapperQuery query =
        query("com.farmlink.notification.mapper.NotificationMapper.findIdsCreatedBefore");
    try (Connection connection = dataSource.getConnection()) {
      assertThat(query.rows(connection)).hasSize(LIMIT);
      assertThat(query.rowsRead(connection))
          .as(() -> query.explain(connection).toString())
          .isBetween(1L, NOTIFICATION_READ_LIMIT);
    }
  }

  @Test
  @DisplayName(
      "[BAT-01] 보관 기간이 지난 발송 기록 1,200건과 PENDING 50건, 남길 기록 1만 건에서 지울 발송 기록 조회는 PENDING 없이 1,000건을 돌려주고 상한까지만 읽는다")
  void expiredOutboxReadsWithinBound() throws Exception {
    MapperQuery query =
        query(
            "com.farmlink.notification.mapper.NotificationOutboxMapper"
                + ".findFinishedIdsCreatedBefore");
    try (Connection connection = dataSource.getConnection()) {
      assertThat(query.rows(connection))
          .hasSize(LIMIT)
          .allSatisfy(row ->
              assertThat(
                      jdbc.queryForObject(
                          "SELECT status FROM notification_outbox WHERE id = ?",
                          String.class,
                          row.values().iterator().next()))
                  .isEqualTo("SENT"));
      assertThat(query.rowsRead(connection))
          .as(() -> query.explain(connection).toString())
          .isBetween(1L, OUTBOX_READ_LIMIT);
    }
  }

  private MapperQuery query(String statement) {
    return MapperQuery.of(
        sqlSessionFactory, statement, Map.of("before", KEPT_FROM, "limit", LIMIT));
  }

  private void insertNotifications(int count, LocalDateTime createdAt) {
    jdbc.update(
        "INSERT /*+ SET_VAR(cte_max_recursion_depth = 10000) */ INTO notification"
            + " (member_id, type, message, created_at)"
            + " WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < ?)"
            + " SELECT ?, 'GRADE_UP', '등급이 올랐습니다', ? FROM seq",
        count,
        memberId,
        createdAt);
  }

  private void insertOutbox(int count, String status, LocalDateTime createdAt) {
    jdbc.update(
        "INSERT /*+ SET_VAR(cte_max_recursion_depth = 10000) */ INTO notification_outbox"
            + " (notification_id, member_id, type, status, attempt_count, send_after,"
            + " next_attempt_at, created_at)"
            + " WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < ?)"
            + " SELECT base.next_id + seq.n, ?, 'GRADE_UP', ?, 1, ?, ?, ? FROM seq"
            + " CROSS JOIN (SELECT COALESCE(MAX(notification_id), 1000000) AS next_id"
            + " FROM notification_outbox) base",
        count,
        memberId,
        status,
        createdAt,
        createdAt,
        createdAt);
  }
}
