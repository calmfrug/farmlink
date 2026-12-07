package com.farmlink.support;

import jakarta.servlet.http.Cookie;
import java.util.List;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 보안 테스트 공통 도구. 로그인 API(S09) 없이 역할이 있는 세션과 CSRF 토큰을 만든다. */
public final class SecurityTestSupport {

  public static final String TOKEN = "test-csrf-token";

  private SecurityTestSupport() {}

  /** 지정한 역할로 인증된 세션. role은 USER 또는 ADMIN. */
  public static MockHttpSession session(String role) {
    SecurityContext context = new SecurityContextImpl();
    context.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(
            "member-" + role, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    MockHttpSession session = new MockHttpSession();
    session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
    return session;
  }

  /** 쿠키와 헤더에 같은 CSRF 토큰을 넣는다. */
  public static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder builder) {
    return builder.cookie(new Cookie("XSRF-TOKEN", TOKEN)).header("X-XSRF-TOKEN", TOKEN);
  }
}
