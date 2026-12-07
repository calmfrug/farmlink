package com.farmlink;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.support.IntegrationTestBase;
import java.sql.Connection;
import java.time.Clock;
import java.time.ZoneId;
import java.util.TimeZone;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

class FarmlinkApplicationTest extends IntegrationTestBase {

  @Autowired ApplicationContext context;
  @Autowired JdbcTemplate jdbc;
  @Autowired DataSource dataSource;

  @Test
  @DisplayName("컨텍스트가 뜨고 Flyway 빈이 있다")
  void contextLoadsWithFlyway() {
    assertThat(context.getBeansOfType(Flyway.class)).hasSize(1);
  }

  @Test
  @DisplayName("테스트 MySQL의 시간대, 문자셋, 정렬이 설정값과 같다")
  void mysqlSettings() {
    var row =
        jdbc.queryForMap(
            "SELECT @@time_zone AS tz, @@character_set_server AS cs, @@collation_server AS col");

    assertThat(row.get("tz")).isEqualTo("+09:00");
    assertThat(row.get("cs")).isEqualTo("utf8mb4");
    assertThat(row.get("col")).isEqualTo("utf8mb4_0900_ai_ci");
  }

  @Test
  @DisplayName("JVM 기본 시간대와 Clock 빈의 zone이 Asia/Seoul이다")
  void jvmAndClockZone() {
    Clock clock = new ClockConfig().clock();

    assertThat(TimeZone.getDefault().toZoneId()).isEqualTo(ZoneId.of("Asia/Seoul"));
    assertThat(clock.getZone()).isEqualTo(ZoneId.of("Asia/Seoul"));
  }

  @Test
  @DisplayName("컨텍스트의 Clock 빈 zone이 Asia/Seoul이다")
  void clockBeanZone() {
    assertThat(context.getBean(Clock.class).getZone()).isEqualTo(ZoneId.of("Asia/Seoul"));
  }

  @Test
  @DisplayName("DataSource 연결의 격리 수준이 TRANSACTION_READ_COMMITTED다")
  void isolationLevelIsReadCommitted() throws Exception {
    try (Connection conn = dataSource.getConnection()) {
      assertThat(conn.getTransactionIsolation()).isEqualTo(Connection.TRANSACTION_READ_COMMITTED);
      try (var st = conn.createStatement();
          var rs = st.executeQuery("SELECT @@transaction_isolation")) {
        rs.next();
        assertThat(rs.getString(1)).isEqualTo("READ-COMMITTED");
      }
    }
  }
}
