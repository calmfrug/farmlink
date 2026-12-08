package com.farmlink.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "farmlink.cookie-secure=true")
@Import(SessionCookieTestBase.Probe.class)
class SecureCookieTest extends SessionCookieTestBase {

  @Test
  @DisplayName("farmlink.cookie-secure=true이면 JSESSIONID가 Secure다")
  void sessionCookieIsSecure() throws Exception {
    assertThat(sessionCookie()).contains("Secure");
  }

  @Test
  @DisplayName("farmlink.cookie-secure=true이면 XSRF-TOKEN이 Secure다")
  void xsrfCookieIsSecure() throws Exception {
    assertThat(xsrfCookie()).contains("Secure");
  }
}
