package com.farmlink.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

class EndedSessionTest {

  private static final LoginMember OLD = new LoginMember(7L, "USER", 0, false, false);
  private static final LoginMember NEW = new LoginMember(7L, "USER", 1, false, false);

  private final SessionRegistryImpl sessionRegistry = new SessionRegistryImpl();
  private final MockHttpSession session = new MockHttpSession();
  private final MockHttpServletRequest request =
      new MockHttpServletRequest() {
        @Override
        public HttpSession getSession(boolean create) {
          return create ? super.getSession(true) : session;
        }
      };

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호 변경이 세션을 꺼낸 직후 그 세션이 로그아웃으로 끝나도 변경은 실행되고 새 세션을 만들지 않는다")
  void refreshDoesNotCreateSession() {
    LoginSessionHandler handler =
        new LoginSessionHandler(
            new HttpSessionSecurityContextRepository(),
            sessionRegistry,
            new CookieCsrfTokenRepository());
    session.invalidate();

    String kept = handler.refreshAfter(() -> NEW, request);

    assertThat(kept).isNull();
    assertThat(sessionRegistry.getAllPrincipals()).isEmpty();
  }

  @Test
  @DisplayName("[MEM-03] 옛 비밀번호의 세션을 꺼낸 직후 다른 요청이 그 세션을 끝내도 401 UNAUTHORIZED다")
  void filterRejectsEndedSession() throws Exception {
    session.invalidate();

    assertThat(statusOfOldLogin()).isEqualTo(401);
  }

  @Test
  @DisplayName("[MEM-03] 옛 비밀번호의 세션을 다시 읽을 때 로그아웃이 인증을 이미 지웠으면 401 UNAUTHORIZED다")
  void filterRejectsClearedAuthentication() throws Exception {
    session.setAttribute(
        HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
        SecurityContextHolder.createEmptyContext());

    assertThat(statusOfOldLogin()).isEqualTo(401);
  }

  private int statusOfOldLogin() throws Exception {
    MemberStatusFilter filter =
        new MemberStatusFilter((memberId, version) -> false, any -> true, any -> true);
    SecurityContextHolder.getContext()
        .setAuthentication(UsernamePasswordAuthenticationToken.authenticated(OLD, null, List.of()));
    MockHttpServletResponse response = new MockHttpServletResponse();
    MockFilterChain chain = new MockFilterChain();

    filter.doFilter(request, response, chain);

    assertThat(chain.getRequest()).isNull();
    return response.getStatus();
  }
}
