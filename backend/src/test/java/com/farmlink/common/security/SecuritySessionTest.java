package com.farmlink.common.security;

import static com.farmlink.support.SecurityTestSupport.session;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Import(SecuritySessionTest.Probe.class)
class SecuritySessionTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired SessionRegistry sessionRegistry;
  @Autowired Environment environment;

  @Test
  @DisplayName("server.servlet.session.timeout은 설정값 30분이다")
  void sessionTimeout() {
    Duration timeout = environment.getProperty("server.servlet.session.timeout", Duration.class);

    assertThat(timeout).isEqualTo(Duration.ofMinutes(30));
  }

  @Test
  @DisplayName("forward-headers-strategy는 none이다")
  void forwardHeadersStrategy() {
    assertThat(environment.getProperty("server.forward-headers-strategy")).isEqualTo("none");
  }

  @Test
  @DisplayName("SessionRegistry에서 expireNow()한 세션으로 보호 경로를 부르면 401 UNAUTHORIZED JSON이다")
  void expiredSession() throws Exception {
    MockHttpSession session = session("USER");
    sessionRegistry.registerNewSession(session.getId(), "member-USER");
    mockMvc.perform(get("/api/applications/mine").session(session)).andExpect(status().isOk());

    sessionRegistry.getSessionInformation(session.getId()).expireNow();

    mockMvc
        .perform(get("/api/applications/mine").session(session))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @TestComponent
  @RestController
  static class Probe {
    @GetMapping("/api/applications/mine")
    String mine() {
      return "ok";
    }
  }
}
