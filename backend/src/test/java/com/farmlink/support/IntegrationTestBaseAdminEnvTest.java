package com.farmlink.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.jdbc.core.JdbcTemplate;

class IntegrationTestBaseAdminEnvTest extends IntegrationTestBase {

  private static final String TEST_PROPERTY_SOURCE = "Inlined Test Properties";

  @Autowired ConfigurableEnvironment environment;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("셸에 ADMIN_EMAIL·ADMIN_PASSWORD가 export돼 있어도 통합 테스트 컨텍스트는 관리자를 만들지 않는다")
  void shellAdminVariablesDoNotCreateAdmin() {
    assertThat(firstSourceNameWith("ADMIN_EMAIL")).isEqualTo(TEST_PROPERTY_SOURCE);
    assertThat(firstSourceNameWith("ADMIN_PASSWORD")).isEqualTo(TEST_PROPERTY_SOURCE);
    assertThat(environment.getProperty("ADMIN_EMAIL")).isEmpty();
    assertThat(environment.getProperty("ADMIN_PASSWORD")).isEmpty();
    assertThat(environment.getProperty("farmlink.admin.email")).isEmpty();
    assertThat(environment.getProperty("farmlink.admin.password")).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE member_type = 'ADMIN'", Long.class))
        .isZero();
  }

  private String firstSourceNameWith(String key) {
    return environment.getPropertySources().stream()
        .filter(source -> source.containsProperty(key))
        .map(PropertySource::getName)
        .findFirst()
        .orElseThrow();
  }
}
