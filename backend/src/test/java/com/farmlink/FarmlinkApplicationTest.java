package com.farmlink;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.security.core.userdetails.UserDetailsService;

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
  @DisplayName("JVM 기본 시간대가 Asia/Seoul이다")
  void jvmZone() {
    assertThat(TimeZone.getDefault().toZoneId()).isEqualTo(ZoneId.of("Asia/Seoul"));
  }

  @Test
  @DisplayName("UserDetailsService 빈이 없어 Boot가 임시 비밀번호 사용자를 만들지 않는다")
  void noUserDetailsService() {
    assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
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
