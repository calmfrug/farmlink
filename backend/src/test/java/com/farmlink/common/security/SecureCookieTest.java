package com.farmlink.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "farmlink.cookie-secure=true")
class SecureCookieTest extends SessionCookieTestBase {

  @Test
  @DisplayName("farmlink.cookie-secure=true이면 JSESSIONID와 XSRF-TOKEN 모두 Secure다")
  void bothCookiesAreSecure() throws Exception {
    assertThat(sessionCookie()).contains("Secure");
    assertThat(xsrfCookie()).contains("Secure");
  }
}
