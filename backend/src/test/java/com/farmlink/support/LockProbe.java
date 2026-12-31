package com.farmlink.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

public final class LockProbe {

  private static final int ER_LOCK_NOWAIT = 3572;

  private final JdbcTemplate other =
      new JdbcTemplate(
          new DriverManagerDataSource(
              IntegrationTestBase.jdbcUrl(),
              IntegrationTestBase.dbUsername(),
              IntegrationTestBase.dbPassword()));

  public void assertExclusive(String table, long id) {
    assertThatThrownBy(() -> select(table, id, "FOR SHARE NOWAIT"))
        .isInstanceOfSatisfying(
            UncategorizedSQLException.class,
            e -> assertThat(e.getSQLException().getErrorCode()).isEqualTo(ER_LOCK_NOWAIT));
  }

  public void assertUnlocked(String table, long id) {
    assertThat(select(table, id, "FOR UPDATE NOWAIT")).isEqualTo(id);
  }

  public void assertShared(String table, long id) {
    assertThat(select(table, id, "FOR SHARE NOWAIT")).isEqualTo(id);
    assertThatThrownBy(() -> select(table, id, "FOR UPDATE NOWAIT"))
        .isInstanceOfSatisfying(
            UncategorizedSQLException.class,
            e -> assertThat(e.getSQLException().getErrorCode()).isEqualTo(ER_LOCK_NOWAIT));
  }

  private Long select(String table, long id, String lock) {
    return other.queryForObject(
        "SELECT id FROM " + table + " WHERE id = ? " + lock, Long.class, id);
  }
}
