package com.farmlink.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

class IntegrationTestBaseAdminEnvTest extends IntegrationTestBase {

  @Autowired Environment environment;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("셸에 ADMIN_EMAIL·ADMIN_PASSWORD가 export돼 있어도 통합 테스트 컨텍스트는 관리자를 만들지 않는다")
  void shellAdminVariablesDoNotCreateAdmin() {
    assertThat(environment.getProperty("farmlink.admin.email")).isEmpty();
    assertThat(environment.getProperty("farmlink.admin.password")).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE member_type = 'ADMIN'", Long.class))
        .isZero();
  }
}
