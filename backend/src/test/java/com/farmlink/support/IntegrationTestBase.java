package com.farmlink.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.mysql.MySQLContainer;

/** 통합 테스트 공통 베이스. MySQL 컨테이너는 테스트 JVM 전체에서 하나만 띄운다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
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
              // 캐시된 테스트 컨텍스트마다 Hikari 풀(최대 10)을 따로 연다. 기본값 151로는 컨텍스트가 늘면 연결이 모자란다.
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
