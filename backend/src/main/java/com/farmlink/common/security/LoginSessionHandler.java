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
import org.springframework.stereotype.Component;

/** 인증을 마친 회원의 세션을 만든다(ARCHITECTURE "인증" 로그인). 로그인 컨트롤러가 호출한다. */
@Component
public class LoginSessionHandler {

  private final SecurityContextRepository securityContextRepository;
  private final SessionRegistry sessionRegistry;
  private final SecurityContextHolderStrategy contextHolder =
      SecurityContextHolder.getContextHolderStrategy();

  public LoginSessionHandler(
      SecurityContextRepository securityContextRepository, SessionRegistry sessionRegistry) {
    this.securityContextRepository = securityContextRepository;
    this.sessionRegistry = sessionRegistry;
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
    SecurityContext context = contextHolder.createEmptyContext();
    context.setAuthentication(authentication);
    contextHolder.setContext(context);
    securityContextRepository.saveContext(context, request, response);

    sessionRegistry.registerNewSession(session.getId(), member);
  }
}
