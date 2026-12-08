package com.farmlink.common.security;

import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CsrfController {

  @GetMapping("/api/auth/csrf")
  CsrfTokenInfo csrf(@Parameter(hidden = true) CsrfToken token) {
    return new CsrfTokenInfo(token.getToken(), token.getHeaderName());
  }
}
