package com.farmlink.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.farmlink.member.domain.EmailNormalizer;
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
  }

  @Test
  @DisplayName("셸에 export된 ADMIN_EMAIL로 된 관리자 회원이 통합 테스트 DB에 없다")
  void shellAdminEmailNotInDatabase() {
    String shellEmail = System.getenv("ADMIN_EMAIL");
    assumeTrue(shellEmail != null && !shellEmail.isBlank(), "ADMIN_EMAIL이 export돼 있지 않음");

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE member_type = 'ADMIN' AND email = ?",
                Long.class,
                EmailNormalizer.normalize(shellEmail)))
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
