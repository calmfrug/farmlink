package com.farmlink.support;

import org.springframework.boot.test.context.TestComponent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@TestComponent
@RestController
public class ProtectedProbe {

  public static final String PATH = "/api/test-probe/protected";

  @GetMapping(PATH)
  String protectedPath() {
    return "ok";
  }
}
