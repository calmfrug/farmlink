package com.farmlink.common.security;

import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.security.web.session.SessionInformationExpiredEvent;
import org.springframework.security.web.session.SessionInformationExpiredStrategy;
import tools.jackson.databind.json.JsonMapper;

/**
 * 필터 단계의 거절을 공통 오류 JSON으로 쓴다. Spring Security 기본 응답은 쓰지 않는다. 방화벽 거절 400, 미인증·세션 만료 401, 역할 불일치 403,
 * CSRF 실패 403 CSRF_INVALID다.
 */
public class ApiSecurityHandlers
    implements AuthenticationEntryPoint,
        AccessDeniedHandler,
        SessionInformationExpiredStrategy,
        RequestRejectedHandler {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException e)
      throws IOException {
    write(response, ErrorCode.UNAUTHORIZED);
  }

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException e)
      throws IOException {
    write(response, e instanceof CsrfException ? ErrorCode.CSRF_INVALID : ErrorCode.FORBIDDEN);
  }

  @Override
  public void onExpiredSessionDetected(SessionInformationExpiredEvent event) throws IOException {
    write(event.getResponse(), ErrorCode.UNAUTHORIZED);
  }

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, RequestRejectedException e)
      throws IOException {
    write(response, ErrorCode.INVALID_INPUT);
  }

  private static void write(HttpServletResponse response, ErrorCode code) throws IOException {
    response.setStatus(code.status().value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding("UTF-8");
    response.getOutputStream().write(MAPPER.writeValueAsBytes(ErrorResponse.of(code)));
  }
}
