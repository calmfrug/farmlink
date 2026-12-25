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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class NotificationOutboxDueRowsReadTest extends IntegrationTestBase {

  private static final LocalDateTime T0 = LocalDateTime.of(2031, 4, 1, 9, 0);
  private static final String STATEMENT =
      "com.farmlink.notification.mapper.NotificationOutboxMapper.findDuePendingIds";

  @Autowired JdbcTemplate jdbc;
  @Autowired SqlSessionFactory sqlSessionFactory;
  @Autowired DataSource dataSource;

  @BeforeEach
  void setUp() {
    jdbc.update("DELETE FROM notification_outbox");
    MemberFixture.insertMany(jdbc, "due-read-", 1, "ACTIVE");
    long memberId =
        jdbc.queryForObject("SELECT id FROM member WHERE email LIKE 'due-read-%'", Long.class);
    for (int i = 0; i < 70; i++) {
      jdbc.update(
          "INSERT INTO notification_outbox (notification_id, member_id, type, status,"
              + " attempt_count, send_after, next_attempt_at, created_at)"
              + " VALUES (?, ?, 'WORK_REMINDER', 'PENDING', ?, ?, ?, ?)",
          1_000_000 + i,
          memberId,
          i < 60 ? 0 : 1,
          T0,
          T0,
          T0);
    }
  }

  @Test
  @DisplayName("[NOT-04] 처음 보내는 알림 60건과 재시도 10건이 있으면 새 알림 조회는 50건을 돌려주고 100행까지만 읽는다")
  void newLaneReadsWithinDueRows() throws Exception {
    MapperQuery query = query(false);
    Connection connection = DataSourceUtils.getConnection(dataSource);

    assertThat(query.rows(connection)).hasSize(50);
    assertThat(query.rowsRead(connection))
        .as(() -> query.explain(connection).toString())
        .isBetween(1L, 100L);
  }

  @Test
  @DisplayName("[NOT-04] 처음 보내는 알림 60건과 재시도 10건이 있으면 재시도 조회는 10건을 돌려주고 150행까지만 읽는다")
  void retryLaneReadsWithinDueRows() throws Exception {
    MapperQuery query = query(true);
    Connection connection = DataSourceUtils.getConnection(dataSource);

    assertThat(query.rows(connection)).hasSize(10);
    assertThat(query.rowsRead(connection))
        .as(() -> query.explain(connection).toString())
        .isBetween(1L, 150L);
  }

  private MapperQuery query(boolean retries) {
    return MapperQuery.of(
        sqlSessionFactory,
        STATEMENT,
        Map.of("now", T0, "afterId", 0L, "limit", 50, "retries", retries));
  }
}
