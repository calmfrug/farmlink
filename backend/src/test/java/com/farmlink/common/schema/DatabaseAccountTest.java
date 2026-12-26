package com.farmlink.common.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.support.IntegrationTestBase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class DatabaseAccountTest extends IntegrationTestBase {

  private static final int TABLE_ACCESS_DENIED = 1142;
  private static final String DML_ONLY =
      "GRANT SELECT, INSERT, UPDATE, DELETE ON `farmlink`.* TO `probe_app`@`%`";
  private static final String APP_USAGE = "GRANT USAGE ON *.* TO `probe_app`@`%`";
  private static final String ALL = "GRANT ALL PRIVILEGES ON `farmlink`.* TO `probe_migration`@`%`";

  private final JdbcTemplate root =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(""), "root", dbPassword()));

  @TempDir private Path temp;

  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void createTable() {
    migrationJdbc().execute("CREATE TABLE account_probe (id INT PRIMARY KEY)");
  }

  @AfterEach
  void dropTable() {
    migrationJdbc().execute("DROP TABLE IF EXISTS account_probe");
    root.execute("DROP USER IF EXISTS probe_app, probe_migration");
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

  @Test
  @DisplayName("계정 스크립트가 어느 문장 뒤에 멈춰도 앱 계정의 전체 권한이나 빈 비밀번호 계정이 마이그레이션 계정과 함께 남지 않는다 (#800)")
  void interruptedAccountScriptLeavesNoExcessAccess() throws Exception {
    createAppAccountWithAllPrivileges();

    List<String> unsafe = new ArrayList<>();
    for (String statement : accountStatements("probe")) {
      root.execute(statement);
      List<String> passwords =
          root.queryForList(
              "SELECT authentication_string FROM mysql.user WHERE user = 'probe_migration'",
              String.class);
      if (passwords.contains("")) {
        unsafe.add("빈 비밀번호: " + statement);
      }
      if (!passwords.isEmpty() && !Set.of(APP_USAGE, DML_ONLY).containsAll(grants("probe_app"))) {
        unsafe.add("앱 계정에 DML 밖의 권한: " + statement);
      }
    }

    assertThat(unsafe).isEmpty();
    assertThat(grants("probe_migration")).contains(ALL);
  }

  @Test
  @DisplayName("계정 스크립트를 새 비밀번호로 다시 돌리면 그 비밀번호로 접속되고 두 계정의 권한은 그대로다 (#800)")
  void rerunChangesPasswordAndKeepsGrants() throws Exception {
    createAppAccountWithAllPrivileges();

    accountStatements("before").forEach(root::execute);
    accountStatements("after").forEach(root::execute);

    assertThat(grants("probe_app")).containsExactlyInAnyOrder(APP_USAGE, DML_ONLY);
    assertThat(grants("probe_migration"))
        .containsExactlyInAnyOrder("GRANT USAGE ON *.* TO `probe_migration`@`%`", ALL);
    assertThat(connectedUser("after")).isEqualTo("probe_migration");
  }

  private String connectedUser(String password) {
    return new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), "probe_migration", password))
        .queryForObject("SELECT SUBSTRING_INDEX(CURRENT_USER(), '@', 1)", String.class);
  }

  private void createAppAccountWithAllPrivileges() {
    root.execute("CREATE USER probe_app IDENTIFIED BY 'probe'");
    root.execute("GRANT ALL ON farmlink.* TO probe_app");
  }

  private List<String> grants(String account) {
    return root.queryForList("SHOW GRANTS FOR " + account, String.class);
  }

  private List<String> accountStatements(String migrationPassword)
      throws IOException, InterruptedException {
    Path sql = temp.resolve("accounts.sql");
    Path mysql = temp.resolve("mysql");
    Files.writeString(mysql, "#!/usr/bin/env bash\ncat > \"$SQL_FILE\"\n");
    assertThat(mysql.toFile().setExecutable(true)).isTrue();
    ProcessBuilder script = new ProcessBuilder("bash", "../deploy/mysql-accounts.sh").inheritIO();
    script
        .environment()
        .putAll(
            Map.of(
                "PATH",
                temp + ":" + System.getenv("PATH"),
                "SQL_FILE",
                sql.toString(),
                "MYSQL_ROOT_PASSWORD",
                dbPassword(),
                "MYSQL_DATABASE",
                "farmlink",
                "MYSQL_USER",
                "probe_app",
                "DB_MIGRATION_USERNAME",
                "probe_migration",
                "DB_MIGRATION_PASSWORD",
                migrationPassword));
    assertThat(script.start().waitFor()).isZero();
    return Files.readAllLines(sql);
  }
}
