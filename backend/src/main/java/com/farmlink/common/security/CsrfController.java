package com.farmlink.common.security;

import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CsrfController {

  /** 토큰을 XSRF-TOKEN 쿠키로 발급하고 같은 값을 본문으로도 돌려준다. */
  @GetMapping("/api/auth/csrf")
  CsrfTokenInfo csrf(@Parameter(hidden = true) CsrfToken token) {
    return new CsrfTokenInfo(token.getToken(), token.getHeaderName());
  }
}
