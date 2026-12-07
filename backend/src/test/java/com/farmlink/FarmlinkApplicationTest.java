package com.farmlink;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

class FarmlinkApplicationTest extends IntegrationTestBase {

  @Autowired private ApplicationContext context;

  @Test
  @DisplayName("애플리케이션 컨텍스트가 Testcontainers MySQL로 뜬다")
  void contextLoads() {
    assertThat(context).isNotNull();
  }

  @Test
  @DisplayName("Flyway 자동 설정이 활성화되어 Flyway 빈이 있다")
  void flywayBeanExists() {
    assertThat(context.getBeansOfType(Flyway.class)).isNotEmpty();
  }
}
