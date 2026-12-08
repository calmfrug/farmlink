package com.farmlink.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.mysql.MySQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {"ADMIN_EMAIL=", "ADMIN_PASSWORD="})
public abstract class IntegrationTestBase {

  private static final MySQLContainer MYSQL =
      new MySQLContainer("mysql:8.4")
          .withDatabaseName("farmlink")
          .withUsername("farmlink")
          .withPassword("farmlink")
          .withCommand(
              "--character-set-server=utf8mb4",
              "--collation-server=utf8mb4_0900_ai_ci",
              "--default-time-zone=+09:00",
              "--max-connections=500");

  static {
    MYSQL.start();
  }

  public static String jdbcUrl() {
    return "jdbc:mysql://%s:%d/farmlink?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul"
        .formatted(MYSQL.getHost(), MYSQL.getMappedPort(3306));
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
