package com.farmlink.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Supplier;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * SPA용 핸들러. 헤더 값은 원값으로 검증하고, 응답마다 토큰을 로드해 XSRF-TOKEN 쿠키가 항상 내려가게 한다. 토큰을 가리지 않는(평문) 핸들러를 쓰므로 {@code
 * GET /api/auth/csrf}가 돌려주는 token을 그대로 헤더에 넣을 수 있다.
 */
public class SpaCsrfTokenRequestHandler extends CsrfTokenRequestAttributeHandler {

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> csrfToken) {
    super.handle(request, response, csrfToken);
    csrfToken.get();
  }
}
