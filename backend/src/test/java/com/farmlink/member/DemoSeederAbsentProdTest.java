package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.member.service.AdminBootstrap;
import com.farmlink.member.service.DemoSeeder;
import com.farmlink.support.IntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@ActiveProfiles(profiles = "prod", inheritProfiles = false)
@TestPropertySource(
    properties = {
      "ALLOWED_HOSTS=localhost",
      "ADMIN_EMAIL=fake-admin@farm.com",
      "ADMIN_PASSWORD=fakeadmin1234",
      "PRIVACY_ENCRYPTION_KEYS=1=MDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDA=",
      "PRIVACY_ACTIVE_KEY_VERSION=1"
    })
class DemoSeederAbsentProdTest extends IntegrationTestBase {

  @Autowired ApplicationContext context;
  @Autowired JdbcTemplate jdbc;

  @AfterEach
  void removeBootstrapAdmin() {
    jdbc.update("DELETE FROM member WHERE member_type = 'ADMIN'");
  }

  @Test
  @DisplayName("prod 프로필 컨텍스트에는 DemoSeeder 빈이 없다")
  void noDemoSeederInProdProfile() {
    assertThat(context.getBeanNamesForType(AdminBootstrap.class)).hasSize(1);
    assertThat(context.getBeanNamesForType(DemoSeeder.class)).isEmpty();
  }
}
