package com.farmlink.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiSecurityHandlersTest {

  @Test
  @DisplayName("이미 커밋된 응답에는 오류 JSON을 쓰지 않는다")
  void committedResponseIsLeftAsIs() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    response.setStatus(200);
    response.getWriter().write("partial");
    response.flushBuffer();

    ApiSecurityHandlers.write(response, ErrorCode.UNAUTHORIZED);

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(response.getContentAsString()).isEqualTo("partial");
  }

  @Test
  @DisplayName("커밋되지 않은 응답에는 상태 코드와 오류 JSON을 쓴다")
  void uncommittedResponseGetsErrorJson() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();

    ApiSecurityHandlers.write(response, ErrorCode.UNAUTHORIZED);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getContentAsString()).contains("\"code\":\"UNAUTHORIZED\"");
  }
}
