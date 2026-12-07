package com.farmlink.common.exception;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class ErrorDispatchTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;

  private void expect(int statusCode, int expected, String code) throws Exception {
    mockMvc
        .perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, statusCode))
        .andExpect(status().is(expected))
        .andExpect(jsonPath("$.code").value(code))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @Test
  @DisplayName("ERROR 디스패치 상태 400은 400 INVALID_INPUT JSON이다")
  void status400() throws Exception {
    expect(400, 400, "INVALID_INPUT");
  }

  @Test
  @DisplayName("ERROR 디스패치 상태 413은 413 PAYLOAD_TOO_LARGE JSON이다")
  void status413() throws Exception {
    expect(413, 413, "PAYLOAD_TOO_LARGE");
  }

  @Test
  @DisplayName("ERROR 디스패치 상태 500과 그 밖의 상태는 500 INTERNAL_ERROR JSON이다")
  void otherStatuses() throws Exception {
    expect(500, 500, "INTERNAL_ERROR");
    expect(502, 500, "INTERNAL_ERROR");
    expect(404, 500, "INTERNAL_ERROR");
  }
}
