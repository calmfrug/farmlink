package com.farmlink.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CompositeLogoutHandler;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfLogoutHandler;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Component;

@Component
public class CurrentSessionLogout {

  private final LogoutHandler handler;

  public CurrentSessionLogout(CsrfTokenRepository csrfTokenRepository) {
    this.handler =
        new CompositeLogoutHandler(
            new CsrfLogoutHandler(csrfTokenRepository),
            new SecurityContextLogoutHandler(),
            new CookieClearingLogoutHandler("JSESSIONID"));
  }

  public void logout(HttpServletRequest request, HttpServletResponse response) {
    handler.logout(
        request,
        response,
        SecurityContextHolder.getContextHolderStrategy().getContext().getAuthentication());
  }
}
