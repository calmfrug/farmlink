package com.farmlink.common.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.support.IntegrationTestBase;
import java.sql.SQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class DatabaseAccountTest extends IntegrationTestBase {

  private static final int TABLE_ACCESS_DENIED = 1142;

  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void createTable() {
    migrationJdbc().execute("CREATE TABLE account_probe (id INT PRIMARY KEY)");
  }

  @AfterEach
  void dropTable() {
    migrationJdbc().execute("DROP TABLE IF EXISTS account_probe");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "DROP TABLE account_probe",
        "TRUNCATE TABLE account_probe",
        "ALTER TABLE account_probe ADD COLUMN extra INT",
        "CREATE TABLE account_probe_new (id INT PRIMARY KEY)"
      })
  @DisplayName("앱 계정이 스키마를 바꾸는 문장은 거절된다 (#690)")
  void appAccountCannotChangeSchema(String sql) {
    assertThatThrownBy(() -> jdbc.execute(sql))
        .rootCause()
        .isInstanceOfSatisfying(
            SQLException.class, e -> assertThat(e.getErrorCode()).isEqualTo(TABLE_ACCESS_DENIED));
  }

  @Test
  @DisplayName("앱 계정은 행을 읽고 쓰고 지운다 (#690)")
  void appAccountChangesRows() {
    jdbc.update("INSERT INTO account_probe VALUES (1)");
    jdbc.update("UPDATE account_probe SET id = 2");

    assertThat(jdbc.queryForObject("SELECT id FROM account_probe", Integer.class)).isEqualTo(2);
    assertThat(jdbc.update("DELETE FROM account_probe")).isEqualTo(1);
  }

  @Test
  @DisplayName("마이그레이션은 모두 마이그레이션 계정이 적용한다 (#690)")
  void migrationAccountAppliesMigrations() {
    assertThat(
            jdbc.queryForList(
                "SELECT DISTINCT installed_by FROM flyway_schema_history", String.class))
        .containsExactly(migrationUsername());
  }
}
