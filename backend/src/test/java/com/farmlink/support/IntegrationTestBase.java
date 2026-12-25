package com.farmlink.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.transaction.TestTransaction;
import org.testcontainers.mysql.MySQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
@Import({DeadlockWatchConfig.class, FastPasswordEncoderConfig.class})
@ExtendWith(DeadlockWatchExtension.class)
@ActiveProfiles("test")
@TestPropertySource(
    properties = {
      "ADMIN_EMAIL=",
      "ADMIN_PASSWORD=",
      "farmlink.admin.otp-required=false",
      "VAPID_PUBLIC_KEY=farmlink-test-vapid-public-key",
      "VAPID_PRIVATE_KEY=",
      "VAPID_SUBJECT="
    })
public abstract class IntegrationTestBase {

  private static final MySQLContainer MYSQL =
      new MySQLContainer("mysql:8.4.13")
          .withDatabaseName("farmlink")
          .withUsername("farmlink")
          .withPassword("farmlink")
          .withTmpFs(Map.of("/var/lib/mysql", "rw"))
          .withCommand(
              "--character-set-server=utf8mb4",
              "--collation-server=utf8mb4_0900_ai_ci",
              "--default-time-zone=+09:00",
              "--max-connections=500",
              "--skip-log-bin",
              "--innodb-flush-log-at-trx-commit=0");

  static {
    MYSQL.start();
  }

  @Autowired private JdbcTemplate committedTestCleanupJdbc;

  @AfterEach
  void deleteRowsLeftByCommittedTests() {
    if (!TestTransaction.isActive()) {
      committedTestCleanupJdbc.update("DELETE FROM notification_outbox");
      committedTestCleanupJdbc.update("DELETE FROM notification");
      committedTestCleanupJdbc.update("DELETE FROM admin_access_log");
    }
  }

  public static String jdbcUrl() {
    return jdbcUrl("farmlink");
  }

  public static String jdbcUrl(String database) {
    return "jdbc:mysql://%s:%d/%s?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul"
        .formatted(MYSQL.getHost(), MYSQL.getMappedPort(3306), database);
  }

  public static String recreateDatabase(String database) {
    try (Connection connection =
            DriverManager.getConnection(jdbcUrl(""), "root", MYSQL.getPassword());
        Statement statement = connection.createStatement()) {
      statement.execute("DROP DATABASE IF EXISTS " + database);
      statement.execute("CREATE DATABASE " + database);
      statement.execute("GRANT ALL ON %s.* TO '%s'@'%%'".formatted(database, MYSQL.getUsername()));
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    return jdbcUrl(database);
  }

  public static String dbUsername() {
    return MYSQL.getUsername();
  }

  public static String dbPassword() {
    return MYSQL.getPassword();
  }

  @DynamicPropertySource
  static void datasourceProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", IntegrationTestBase::jdbcUrl);
    registry.add("spring.datasource.username", MYSQL::getUsername);
    registry.add("spring.datasource.password", MYSQL::getPassword);
  }
}
