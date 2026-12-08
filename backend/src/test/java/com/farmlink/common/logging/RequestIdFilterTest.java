package com.farmlink.common.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.ProbeSecurityConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Import({RequestIdFilterTest.Probe.class, ProbeSecurityConfig.class})
@ExtendWith(OutputCaptureExtension.class)
class RequestIdFilterTest extends IntegrationTestBase {

  private static final String UUID_V4 =
      "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";

  @Autowired MockMvc mockMvc;

  @Test
  @DisplayName("X-Request-Id가 없으면 응답 헤더에 UUID v4 값이 있다")
  void generated() throws Exception {
    mockMvc
        .perform(get("/__rid__/ok"))
        .andExpect(status().isOk())
        .andExpect(header().string("X-Request-Id", matchesPattern(UUID_V4)));
  }

  @Test
  @DisplayName("형식에 맞는 X-Request-Id는 응답 헤더에 같은 값으로 온다")
  void echoed() throws Exception {
    mockMvc
        .perform(get("/__rid__/ok").header("X-Request-Id", "abc-123-DEF"))
        .andExpect(header().string("X-Request-Id", "abc-123-DEF"));
  }

  @Test
  @DisplayName("형식을 벗어난 X-Request-Id는 거절하지 않고 새 UUID v4를 준다")
  void invalidReplaced() throws Exception {
    mockMvc
        .perform(get("/__rid__/ok").header("X-Request-Id", "a".repeat(65)))
        .andExpect(status().isOk())
        .andExpect(header().string("X-Request-Id", matchesPattern(UUID_V4)));
    mockMvc
        .perform(get("/__rid__/ok").header("X-Request-Id", "bad id!"))
        .andExpect(status().isOk())
        .andExpect(header().string("X-Request-Id", matchesPattern(UUID_V4)));
  }

  @Test
  @DisplayName("오류 응답(404, 500)에도 X-Request-Id 헤더가 있다")
  void onErrorResponses() throws Exception {
    mockMvc
        .perform(
            get("/api/__nothing__")
                .with(
                    org.springframework.security.test.web.servlet.request
                        .SecurityMockMvcRequestPostProcessors.user("u")
                        .roles("USER")))
        .andExpect(status().isNotFound())
        .andExpect(header().exists("X-Request-Id"));
    mockMvc
        .perform(get("/__rid__/boom"))
        .andExpect(status().isInternalServerError())
        .andExpect(header().exists("X-Request-Id"));
  }

  @Test
  @DisplayName("요청 처리 중 로그 줄에 요청 ID가 있고 요청이 끝나면 MDC requestId가 비어 있다")
  void mdcInLogAndCleared(CapturedOutput output) throws Exception {
    mockMvc.perform(get("/__rid__/log").header("X-Request-Id", "rid-log-1")).andReturn();

    assertThat(output.getOut()).containsPattern("\\[rid-log-1\\] .*rid-marker-line");
    assertThat(MDC.get("requestId")).isNull();
  }

  @TestComponent
  @RestController
  static class Probe {
    private static final Logger log = LoggerFactory.getLogger(Probe.class);

    @GetMapping("/__rid__/ok")
    String ok() {
      return "ok";
    }

    @GetMapping("/__rid__/boom")
    String boom() {
      throw new IllegalStateException("x");
    }

    @GetMapping("/__rid__/log")
    String logging() {
      log.info("rid-marker-line");
      return "ok";
    }
  }
}
