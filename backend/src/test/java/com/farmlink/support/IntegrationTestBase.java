package com.farmlink.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.mysql.MySQLContainer;

/** 테스트 전체가 컨테이너 하나를 공유하는 통합 테스트 베이스 (static 싱글턴). */
@SpringBootTest
public abstract class IntegrationTestBase {

  private static final MySQLContainer MYSQL =
      new MySQLContainer("mysql:8.4")
          .withEnv("TZ", "Asia/Seoul")
          .withCommand(
              "--character-set-server=utf8mb4",
              "--collation-server=utf8mb4_unicode_ci",
              "--default-time-zone=+09:00")
          .withUrlParam("serverTimezone", "Asia/Seoul")
          .withUrlParam("characterEncoding", "UTF-8");

  static {
    MYSQL.start();
  }

  @DynamicPropertySource
  static void datasourceProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
    registry.add("spring.datasource.username", MYSQL::getUsername);
    registry.add("spring.datasource.password", MYSQL::getPassword);
    registry.add("farmlink.upload-dir", () -> System.getProperty("java.io.tmpdir"));
  }
}
