package com.farmlink.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Supplier;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * 헤더 값은 원값으로 검증하고, 응답마다 토큰을 로드해 XSRF-TOKEN 쿠키가 항상 내려가게 한다. 기본 구현은 헤더가 없으면 요청 파라미터에서 토큰을 찾는데, 이때
 * Tomcat이 multipart 본문을 인증 전에 임시 파일로 푼다.
 */
public class SpaCsrfTokenRequestHandler extends CsrfTokenRequestAttributeHandler {

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> csrfToken) {
    super.handle(request, response, csrfToken);
    csrfToken.get();
  }

  @Override
  public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken csrfToken) {
    return request.getHeader(csrfToken.getHeaderName());
  }
}
