package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MapperQuery;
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
  private static final long UNREAD_READ_LIMIT = 300L;

  @Autowired JdbcTemplate jdbc;
  @Autowired SqlSessionFactory sqlSessionFactory;
  @Autowired DataSource dataSource;

  private static final long MEMBER_BASE = 900_000_000L;
  private static final int MEMBERS = 100;

  @BeforeEach
  void setUp() {
    tearDown();
    insertNotifications(5_000, KEPT_FROM.minusDays(1));
    insertNotifications(10_000, KEPT_FROM.plusDays(1));
    insertOutbox(50, "PENDING", KEPT_FROM.minusDays(1));
    insertOutbox(5_000, "SENT", KEPT_FROM.minusDays(1));
    insertOutbox(10_000, "SENT", KEPT_FROM.plusDays(1));
    jdbc.queryForList("ANALYZE TABLE notification, notification_outbox");
  }

  @AfterEach
  void tearDown() {
    jdbc.update("DELETE FROM notification_outbox");
    jdbc.update(
        "DELETE FROM notification WHERE member_id BETWEEN ? AND ?",
        MEMBER_BASE,
        MEMBER_BASE + MEMBERS);
  }

  @Test
  @DisplayName(
      "[BAT-01] 보관 기간이 지난 알림 5,000건과 남길 알림 1만 건(회원 100명)에서 지울 알림 조회는 1,000건을 돌려주고 상한까지만 읽는다")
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
      "[BAT-01] 보관 기간이 지난 발송 기록 5,000건과 PENDING 50건, 남길 기록 1만 건에서 지울 발송 기록 조회는 보관 기간 안의 PENDING 없이 1,000건을 돌려주고 상한까지만 읽는다")
  void expiredOutboxReadsWithinBound() throws Exception {
    MapperQuery query =
        query("com.farmlink.notification.mapper.NotificationOutboxMapper" + ".findExpiredIds");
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

  @Test
  @DisplayName("[NOT-01] 회원 100명의 알림 1만 5,000건에서 한 회원의 안 읽은 수는 보관 기간 안의 100건만 세고 상한까지만 읽는다")
  void unreadCountReadsWithinBound() throws Exception {
    MapperQuery query = memberQuery("countUnread");
    try (Connection connection = dataSource.getConnection()) {
      assertThat(query.rows(connection).get(0).values()).containsExactly(100L);
      assertThat(query.rowsRead(connection))
          .as(() -> query.explain(connection).toString())
          .isBetween(1L, UNREAD_READ_LIMIT);
    }
  }

  @Test
  @DisplayName("[NOT-01] 회원 100명의 알림 1만 5,000건에서 모두 읽음이 고르는 한 회원의 알림은 보관 기간 안의 100건이고 상한까지만 읽는다")
  void unreadIdsReadWithinBound() throws Exception {
    MapperQuery query = memberQuery("findUnreadIds");
    try (Connection connection = dataSource.getConnection()) {
      assertThat(query.rows(connection)).hasSize(100);
      assertThat(query.rowsRead(connection))
          .as(() -> query.explain(connection).toString())
          .isBetween(1L, UNREAD_READ_LIMIT);
    }
  }

  private MapperQuery memberQuery(String statement) {
    return MapperQuery.of(
        sqlSessionFactory,
        "com.farmlink.notification.mapper.NotificationMapper." + statement,
        Map.of("memberId", MEMBER_BASE + 1, "visibleFrom", KEPT_FROM));
  }

  private MapperQuery query(String statement) {
    return MapperQuery.of(
        sqlSessionFactory,
        statement,
        Map.of(
            "before", KEPT_FROM,
            "finishedBefore", KEPT_FROM,
            "pendingBefore", KEPT_FROM.minusDays(60),
            "limit", LIMIT));
  }

  private void insertNotifications(int count, LocalDateTime createdAt) {
    jdbc.update(
        "INSERT /*+ SET_VAR(cte_max_recursion_depth = 10000) */ INTO notification"
            + " (member_id, type, message, created_at)"
            + " WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < ?)"
            + " SELECT ? + seq.n % ?, 'GRADE_UP', '등급이 올랐습니다', ? FROM seq",
        count, MEMBER_BASE, MEMBERS, createdAt);
  }

  private void insertOutbox(int count, String status, LocalDateTime createdAt) {
    jdbc.update(
        "INSERT /*+ SET_VAR(cte_max_recursion_depth = 10000) */ INTO notification_outbox"
            + " (notification_id, member_id, type, status, attempt_count, send_after,"
            + " next_attempt_at, created_at)"
            + " WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < ?)"
            + " SELECT base.next_id + seq.n, ? + seq.n % ?, 'GRADE_UP', ?, 1, ?, ?, ? FROM seq"
            + " CROSS JOIN (SELECT COALESCE(MAX(notification_id), 1000000) AS next_id"
            + " FROM notification_outbox) base",
        count, MEMBER_BASE, MEMBERS, status, createdAt, createdAt, createdAt);
  }
}
