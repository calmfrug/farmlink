package com.farmlink.common.security;

import com.farmlink.common.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.WebUtils;

/** 빈으로 등록하면 서블릿 필터로도 등록되므로 SecurityConfig가 직접 만든다. */
public class MemberStatusFilter extends OncePerRequestFilter {

  private static final RequestMatcher LOGIN =
      PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/login");

  private final MemberStatusReader memberStatusReader;
  private final RequestMatcher passwordChangeAllowed;
  private final RequestMatcher otpSetupAllowed;
  private final SecurityContextHolderStrategy contextHolder =
      SecurityContextHolder.getContextHolderStrategy();

  public MemberStatusFilter(
      MemberStatusReader memberStatusReader,
      RequestMatcher passwordChangeAllowed,
      RequestMatcher otpSetupAllowed) {
    this.memberStatusReader = memberStatusReader;
    this.passwordChangeAllowed = passwordChangeAllowed;
    this.otpSetupAllowed = otpSetupAllowed;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Authentication authentication = contextHolder.getContext().getAuthentication();
    if (authentication == null || !(authentication.getPrincipal() instanceof LoginMember member)) {
      chain.doFilter(request, response);
      return;
    }
    if (!memberStatusReader.isCurrent(member.id(), member.credentialVersion())) {
      SecurityContext refreshed = refreshedContextOrInvalidate(member, request);
      if (refreshed != null) {
        contextHolder.setContext(refreshed);
        doFilterInternal(request, response, chain);
        return;
      }
      contextHolder.clearContext();
      if (!LOGIN.matches(request)) {
        ApiSecurityHandlers.write(response, ErrorCode.UNAUTHORIZED);
        return;
      }
    } else if (member.passwordChangeRequired()) {
      if (!passwordChangeAllowed.matches(request)) {
        ApiSecurityHandlers.write(response, ErrorCode.PASSWORD_CHANGE_REQUIRED);
        return;
      }
    } else if (member.otpSetupRequired() && !otpSetupAllowed.matches(request)) {
      ApiSecurityHandlers.write(response, ErrorCode.OTP_SETUP_REQUIRED);
      return;
    }
    chain.doFilter(request, response);
  }

  private static SecurityContext refreshedContextOrInvalidate(
      LoginMember stale, HttpServletRequest request) {
    HttpSession session = request.getSession(false);
    if (session == null) {
      return null;
    }
    try {
      synchronized (WebUtils.getSessionMutex(session)) {
        if (session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)
                instanceof SecurityContext context
            && context.getAuthentication() instanceof Authentication refreshed
            && refreshed.getPrincipal() instanceof LoginMember current
            && current.id().equals(stale.id())
            && current.credentialVersion() > stale.credentialVersion()) {
          return context;
        }
        session.invalidate();
        return null;
      }
    } catch (IllegalStateException e) {
      return null;
    }
  }
}
