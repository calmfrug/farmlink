package com.farmlink;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.farmlink.support.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@ActiveProfiles(profiles = "prod", inheritProfiles = false)
@TestPropertySource(properties = "farmlink.allowed-hosts=localhost")
class ApiDocsProdProfileTest extends IntegrationTestBase {

  private static final org.springframework.test.web.servlet.request.RequestPostProcessor ADMIN =
      org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
          .user("admin")
          .roles("ADMIN");

  @Autowired MockMvc mockMvc;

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
