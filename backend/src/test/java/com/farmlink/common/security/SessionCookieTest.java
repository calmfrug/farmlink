package com.farmlink.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;

@Import(SessionCookieTestBase.Probe.class)
class SessionCookieTest extends SessionCookieTestBase {

  @Test
  @DisplayName("test 프로필에서 세션을 만들면 JSESSIONID는 HttpOnly, SameSite=Lax, Path=/이고 Secure가 없다")
  void sessionCookieAttributes() throws Exception {
    String cookie = sessionCookie();

    assertThat(cookie).contains("HttpOnly").contains("SameSite=Lax").contains("Path=/");
    assertThat(cookie).doesNotContain("Secure");
  }

  @Test
  @DisplayName("GET /api/auth/csrf의 XSRF-TOKEN 쿠키는 HttpOnly 없음, SameSite=Lax, Path=/이고 Secure가 없다")
  void csrfCookieAttributes() throws Exception {
    String cookie = xsrfCookie();

    assertThat(cookie).doesNotContain("HttpOnly").contains("SameSite=Lax").contains("Path=/");
    assertThat(cookie).doesNotContain("Secure");
  }
}
