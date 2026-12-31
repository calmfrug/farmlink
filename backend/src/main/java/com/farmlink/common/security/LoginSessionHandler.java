package com.farmlink.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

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
    if (request.getSession(false) != null) {
      request.changeSessionId();
    }
    request.getSession(true);
    Authentication authentication = authenticationOf(member);
    csrfStrategy.onAuthentication(authentication, request, response);
    save(authentication, request, response);
  }

  public String refresh(LoginMember member, HttpServletRequest request) {
    HttpSession session = request.getSession(false);
    if (session == null) {
      return null;
    }
    SecurityContext context = contextOf(authenticationOf(member));
    try {
      session.setAttribute(
          HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
    } catch (IllegalStateException e) {
      return null;
    }
    contextHolder.setContext(context);
    sessionRegistry.registerNewSession(session.getId(), member);
    return session.getId();
  }

  public String refreshAfter(Supplier<LoginMember> change, HttpServletRequest request) {
    synchronized (mutexOf(request.getSession(false))) {
      return refresh(change.get(), request);
    }
  }

  private static Object mutexOf(HttpSession session) {
    if (session == null) {
      return new Object();
    }
    try {
      return WebUtils.getSessionMutex(session);
    } catch (IllegalStateException e) {
      return new Object();
    }
  }

  private static Authentication authenticationOf(LoginMember member) {
    return UsernamePasswordAuthenticationToken.authenticated(
        member, null, List.of(new SimpleGrantedAuthority("ROLE_" + member.memberType())));
  }

  private SecurityContext contextOf(Authentication authentication) {
    SecurityContext context = contextHolder.createEmptyContext();
    context.setAuthentication(authentication);
    return context;
  }

  private void save(
      Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
    SecurityContext context = contextOf(authentication);
    contextHolder.setContext(context);
    securityContextRepository.saveContext(context, request, response);
    sessionRegistry.registerNewSession(request.getSession().getId(), authentication.getPrincipal());
  }
}
