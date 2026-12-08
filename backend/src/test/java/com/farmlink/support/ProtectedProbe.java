package com.farmlink.support;

import org.springframework.boot.test.context.TestComponent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 로그인 세션 테스트용 보호 경로. URL 규칙의 나머지 /api/** 행이라 USER만 통과한다. */
@TestComponent
@RestController
public class ProtectedProbe {

  public static final String PATH = "/api/test-probe/protected";

  @GetMapping(PATH)
  String protectedPath() {
    return "ok";
  }
}
