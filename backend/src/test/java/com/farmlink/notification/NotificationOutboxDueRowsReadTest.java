package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MapperQuery;
import com.farmlink.support.MemberFixture;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class NotificationOutboxDueRowsReadTest extends IntegrationTestBase {

  private static final LocalDateTime T0 = LocalDateTime.of(2031, 4, 1, 9, 0);
  private static final String STATEMENT =
      "com.farmlink.notification.mapper.NotificationOutboxMapper.findDuePendingIds";

  private static final long NEW_LANE_LIMIT = 120L;
  private static final long RETRY_LANE_LIMIT = 200L;

  @Autowired JdbcTemplate jdbc;
  @Autowired SqlSessionFactory sqlSessionFactory;
  @Autowired DataSource dataSource;

  @BeforeEach
  void setUp() {
    jdbc.update("DELETE FROM notification_outbox");
    MemberFixture.insertMany(jdbc, "due-read-", 1, "ACTIVE");
    long memberId =
        jdbc.queryForObject("SELECT id FROM member WHERE email LIKE 'due-read-%'", Long.class);
    for (int i = 0; i < 100; i++) {
      insert(memberId, "SENT", 1, T0.minusDays(1));
    }
    for (int i = 0; i < 90; i++) {
      insert(memberId, "PENDING", i % 3 == 0 ? 1 : 0, T0);
    }
    for (int i = 0; i < 300; i++) {
      insert(memberId, "PENDING", 0, T0.plusHours(1));
    }
    jdbc.queryForList("ANALYZE TABLE notification_outbox");
  }

  @AfterEach
  void tearDown() {
    jdbc.update("DELETE FROM notification_outbox");
    jdbc.update("DELETE FROM member WHERE email LIKE 'due-read-%'");
  }

  @Test
  @DisplayName("[NOT-04] 보낼 차례인 새 알림 60건과 재시도 30건이 섞여 있으면 새 알림 조회는 새 알림 50건만 돌려주고 상한까지만 읽는다")
  void newLaneReadsWithinBound() throws Exception {
    MapperQuery query = query(false);
    try (Connection connection = dataSource.getConnection()) {
      assertThat(attemptCounts(query.rows(connection))).hasSize(50).containsOnly(0);
      assertThat(query.rowsRead(connection))
          .as(() -> query.explain(connection).toString())
          .isBetween(1L, NEW_LANE_LIMIT);
    }
  }

  @Test
  @DisplayName("[NOT-04] 보낼 차례인 새 알림 60건과 재시도 30건이 섞여 있으면 재시도 조회는 재시도 30건만 돌려주고 상한까지만 읽는다")
  void retryLaneReadsWithinBound() throws Exception {
    MapperQuery query = query(true);
    try (Connection connection = dataSource.getConnection()) {
      assertThat(attemptCounts(query.rows(connection))).hasSize(30).containsOnly(1);
      assertThat(query.rowsRead(connection))
          .as(() -> query.explain(connection).toString())
          .isBetween(1L, RETRY_LANE_LIMIT);
    }
  }

  private List<Integer> attemptCounts(List<Map<String, Object>> rows) {
    return rows.stream()
        .map(row ->
            jdbc.queryForObject(
                "SELECT attempt_count FROM notification_outbox WHERE id = ?",
                Integer.class,
                row.values().iterator().next()))
        .toList();
  }

  private void insert(long memberId, String status, int attemptCount, LocalDateTime sendAfter) {
    jdbc.update(
        "INSERT INTO notification_outbox (notification_id, member_id, type, status,"
            + " attempt_count, send_after, next_attempt_at, created_at)"
            + " VALUES ((SELECT COALESCE(MAX(o.notification_id), 1000000) + 1"
            + " FROM notification_outbox o), ?, 'WORK_REMINDER', ?, ?, ?, ?, ?)",
        memberId,
        status,
        attemptCount,
        sendAfter,
        sendAfter,
        sendAfter);
  }

  private MapperQuery query(boolean retries) {
    return MapperQuery.of(
        sqlSessionFactory,
        STATEMENT,
        Map.of("now", T0, "afterId", 0L, "limit", 50, "retries", retries));
  }
}
