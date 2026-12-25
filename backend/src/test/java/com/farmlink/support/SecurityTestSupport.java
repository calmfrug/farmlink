package com.farmlink.support;

import jakarta.servlet.http.Cookie;
import java.util.List;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

public final class SecurityTestSupport {

  public static final String TOKEN = "test-csrf-token";

  private SecurityTestSupport() {}

  public static MockHttpSession session(String role) {
    SecurityContext context = new SecurityContextImpl();
    context.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(
            "member-" + role, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    MockHttpSession session = new MockHttpSession();
    session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
    return session;
  }

  public static <B extends AbstractMockHttpServletRequestBuilder<B>> B sameOrigin(B builder) {
    return builder.header("Sec-Fetch-Site", "same-origin");
  }

  public static <B extends AbstractMockHttpServletRequestBuilder<B>> B withToken(B builder) {
    return builder.cookie(new Cookie("XSRF-TOKEN", TOKEN)).header("X-XSRF-TOKEN", TOKEN);
  }
}
