package com.farmlink;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.farmlink.support.IntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@ActiveProfiles(profiles = "prod", inheritProfiles = false)
@TestPropertySource(
    properties = {
      "ALLOWED_HOSTS=localhost",
      "ADMIN_EMAIL=fake-admin@farm.com",
      "ADMIN_PASSWORD=fakeadmin1234",
      "PRIVACY_ENCRYPTION_KEYS=1=MDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDA=",
      "PRIVACY_ACTIVE_KEY_VERSION=1"
    })
class ApiDocsProdProfileTest extends IntegrationTestBase {

  private static final RequestPostProcessor ADMIN = user("admin").roles("ADMIN");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @AfterEach
  void removeBootstrapAdmin() {
    jdbc.update("DELETE FROM member WHERE member_type = 'ADMIN'");
  }

  @Test
  @DisplayName("prod 프로필에서 springdoc 엔드포인트가 등록되지 않는다")
  void apiDocsDisabled() throws Exception {
    int apiDocs =
        mockMvc.perform(get("/v3/api-docs").with(ADMIN)).andReturn().getResponse().getStatus();
    int swagger =
        mockMvc
            .perform(get("/swagger-ui/index.html").with(ADMIN))
            .andReturn()
            .getResponse()
            .getStatus();

    assertThat(apiDocs).isEqualTo(404);
    assertThat(swagger).isEqualTo(404);
  }
}
