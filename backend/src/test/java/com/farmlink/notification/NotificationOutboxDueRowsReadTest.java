package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.notification.domain.DueOutboxRow;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MapperQuery;
import com.farmlink.support.MemberFixture;
import java.sql.Connection;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class NotificationOutboxDueRowsReadTest extends IntegrationTestBase {

  private static final LocalDateTime T0 = LocalDateTime.of(2031, 4, 1, 9, 0);
  private static final String STATEMENT =
      "com.farmlink.notification.mapper.NotificationOutboxMapper.findDuePending";

  private static final long NEW_LANE_LIMIT = 120L;
  private static final long RETRY_LANE_LIMIT = 80L;
  private static final long FULL_BATCH_LIMIT = 120L;
  private static final long SHORT_BATCH_LIMIT = 60L;
  private static final int BULK_ROWS = 17_000;

  @Autowired JdbcTemplate jdbc;
  @Autowired NotificationOutboxMapper outboxMapper;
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

  @ParameterizedTest(name = "{0}")
  @MethodSource("bulkCases")
  @DisplayName("[NOT-04] 끝난 기록 17,000건 뒤에 대기 행 17,000건이 몰려도 첫 묶음 조회는 그 줄의 보낼 차례인 행만 돌려주고 상한까지만 읽는다")
  void firstBatchReadsWithinBoundWhenRowsPileUp(
      String name, int bulkAttempts, Duration bulkDue, boolean retries, long rowsReadLimit)
      throws Exception {
    long memberId =
        jdbc.queryForObject("SELECT id FROM member WHERE email LIKE 'due-read-%'", Long.class);
    jdbc.update("DELETE FROM notification_outbox");
    insertBulk(memberId, 0, "SENT", 1, T0.minusDays(1));
    insertBulk(memberId, BULK_ROWS, "PENDING", bulkAttempts, T0.plus(bulkDue));
    for (int i = 0; i < 20; i++) {
      insert(memberId, "PENDING", retries ? 1 : 0, T0);
    }
    jdbc.queryForList("ANALYZE TABLE notification_outbox");
    MapperQuery query = query(retries);
    try (Connection connection = dataSource.getConnection()) {
      assertThat(attemptCounts(query.rows(connection)))
          .hasSizeBetween(20, 50)
          .containsOnly(retries ? 1 : 0);
      assertThat(query.rowsRead(connection))
          .as(() -> query.explain(connection).toString())
          .isBetween(1L, rowsReadLimit);
    }
  }

  @Test
  @DisplayName("[NOT-04] 둘째 묶음은 첫 묶음의 마지막 행 다음부터 상한까지만 읽는다")
  void secondBatchReadsWithinBound() throws Exception {
    long memberId =
        jdbc.queryForObject("SELECT id FROM member WHERE email LIKE 'due-read-%'", Long.class);
    jdbc.update("DELETE FROM notification_outbox");
    insertBulk(memberId, 0, "PENDING", 0, T0);
    jdbc.queryForList("ANALYZE TABLE notification_outbox");
    Map<String, Object> params = params(false);
    params.put("after", outboxMapper.findDuePending(T0, null, 50, false).getLast());
    MapperQuery query = MapperQuery.of(sqlSessionFactory, STATEMENT, params);
    try (Connection connection = dataSource.getConnection()) {
      assertThat(query.rows(connection)).hasSize(50);
      assertThat(query.rowsRead(connection))
          .as(() -> query.explain(connection).toString())
          .isBetween(1L, FULL_BATCH_LIMIT);
    }
  }

  @Test
  @DisplayName(
      "[NOT-04] 보낼 차례가 된 시각이 id 순서와 다르고 같은 시각이 묶음 경계에 걸려도 묶음을 이어 읽으면 시각, id 순서로 빠짐없이 한 번씩 나온다")
  void batchesCoverEveryDueRowOnceInDueOrder() {
    long memberId =
        jdbc.queryForObject("SELECT id FROM member WHERE email LIKE 'due-read-%'", Long.class);
    jdbc.update("DELETE FROM notification_outbox");
    for (int i = 0; i < 120; i++) {
      insert(memberId, "PENDING", 0, T0.minusMinutes(i / 40));
    }
    List<Long> expected =
        jdbc.queryForList(
            "SELECT id FROM notification_outbox ORDER BY next_attempt_at, id", Long.class);

    List<Long> read = new ArrayList<>();
    DueOutboxRow after = null;
    List<DueOutboxRow> batch;
    do {
      batch = outboxMapper.findDuePending(T0, after, 50, false);
      batch.forEach(row -> read.add(row.id()));
      after = batch.isEmpty() ? null : batch.getLast();
    } while (batch.size() == 50);

    assertThat(read).isEqualTo(expected);
  }

  static Stream<Arguments> bulkCases() {
    return Stream.of(
        Arguments.of(
            "보낼 차례인 재시도가 쌓인 장애 중의 새 알림", 1, Duration.ofMinutes(-5), false, SHORT_BATCH_LIMIT),
        Arguments.of("새 알림이 몰린 때의 재시도", 0, Duration.ZERO, true, SHORT_BATCH_LIMIT),
        Arguments.of("새 알림이 몰린 때의 새 알림", 0, Duration.ZERO, false, FULL_BATCH_LIMIT),
        Arguments.of(
            "9시를 기다리는 새 알림이 쌓인 새벽의 새 알림", 0, Duration.ofHours(8), false, SHORT_BATCH_LIMIT));
  }

  private void insertBulk(
      long memberId, int firstId, String status, int attemptCount, LocalDateTime sendAfter) {
    jdbc.update(
        "INSERT /*+ SET_VAR(cte_max_recursion_depth = 17000) */ INTO notification_outbox"
            + " (notification_id, member_id, type, status, attempt_count, send_after,"
            + " next_attempt_at, created_at)"
            + " WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < ?)"
            + " SELECT ? + seq.n, ?, 'WORK_REMINDER', ?, ?, ?, ?, ? FROM seq",
        BULK_ROWS,
        firstId,
        memberId,
        status,
        attemptCount,
        sendAfter,
        sendAfter,
        sendAfter);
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

  private static Map<String, Object> params(boolean retries) {
    Map<String, Object> params = new HashMap<>();
    params.put("now", T0);
    params.put("after", null);
    params.put("limit", 50);
    params.put("retries", retries);
    return params;
  }

  private MapperQuery query(boolean retries) {
    return MapperQuery.of(sqlSessionFactory, STATEMENT, params(retries));
  }
}
