package com.farmlink;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.ProbeSecurityConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 중첩 TestComponent 컨트롤러가 이 테스트에만 등록되는지 보이는 호스트. OpenApiExportTest가 경로 누수를 확인한다. */
@Import({TestOnlyControllerHostTest.OnlyHere.class, ProbeSecurityConfig.class})
class TestOnlyControllerHostTest extends IntegrationTestBase {

  static final String PATH = "/__test-only__/ping";

  @Autowired MockMvc mockMvc;

  @Test
  @DisplayName("중첩 TestComponent 컨트롤러는 이 테스트 컨텍스트에서만 응답한다")
  void controllerAvailableHere() throws Exception {
    mockMvc.perform(get(PATH)).andExpect(status().isOk());
  }

  @TestComponent
  @RestController
  static class OnlyHere {
    @GetMapping(PATH)
    String ping() {
      return "pong";
    }
  }
}
