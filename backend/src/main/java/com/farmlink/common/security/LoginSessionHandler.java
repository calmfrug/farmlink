package com.farmlink.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Component;

/**
 * 인증을 마친 회원의 세션을 만든다(ARCHITECTURE "인증" 로그인). 세션 id 교체, CSRF 토큰 교체, SecurityContext 저장,
 * SessionRegistry 등록 순서다. 로그인 컨트롤러가 호출한다.
 */
@Component
public class LoginSessionHandler {

  private final SecurityContextRepository securityContextRepository;
  private final SessionRegistry sessionRegistry;
  private final CsrfAuthenticationStrategy csrfStrategy;
  private final SecurityContextHolderStrategy contextHolder =
      SecurityContextHolder.getContextHolderStrategy();

  public LoginSessionHandler(
      SecurityContextRepository securityContextRepository,
      SessionRegistry sessionRegistry,
      CsrfTokenRepository csrfTokenRepository) {
    this.securityContextRepository = securityContextRepository;
    this.sessionRegistry = sessionRegistry;
    this.csrfStrategy = new CsrfAuthenticationStrategy(csrfTokenRepository);
    // SPA 핸들러가 새 토큰을 바로 만들어 로그인 응답에 새 XSRF-TOKEN 쿠키가 내려간다.
    this.csrfStrategy.setRequestHandler(new SpaCsrfTokenRequestHandler());
  }

  public void establish(
      LoginMember member, HttpServletRequest request, HttpServletResponse response) {
    // 세션 고정 방지: 로그인 전 세션이 있으면 id만 바꾸고, 없으면 새로 만든다.
    if (request.getSession(false) != null) {
      request.changeSessionId();
    }
    HttpSession session = request.getSession(true);

    Authentication authentication =
        UsernamePasswordAuthenticationToken.authenticated(
            member, null, List.of(new SimpleGrantedAuthority("ROLE_" + member.memberType())));
    // 로그인 전 토큰을 버리고 새로 발급한다(formLogin이 하는 것과 같다). 미리 심어 둔 토큰을 로그인 뒤에 쓰지 못한다.
    csrfStrategy.onAuthentication(authentication, request, response);

    SecurityContext context = contextHolder.createEmptyContext();
    context.setAuthentication(authentication);
    contextHolder.setContext(context);
    securityContextRepository.saveContext(context, request, response);

    sessionRegistry.registerNewSession(session.getId(), member);
  }
}
