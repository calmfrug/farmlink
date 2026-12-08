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

/** gradle test 태스크가 켜는 시스템 속성 프로필을 비워, 프로필 없이 기동한 상태를 만든다. */
@ActiveProfiles(
    profiles = {},
    inheritProfiles = false)
@TestPropertySource(properties = "spring.profiles.active=")
class ApiDocsNoProfileTest extends IntegrationTestBase {

  private static final org.springframework.test.web.servlet.request.RequestPostProcessor ADMIN =
      org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
          .user("admin")
          .roles("ADMIN");

  @Autowired MockMvc mockMvc;

  @Test
  @DisplayName("프로필 없이 기동하면 springdoc 엔드포인트가 등록되지 않는다")
  void apiDocsDisabledWithoutProfile() throws Exception {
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
