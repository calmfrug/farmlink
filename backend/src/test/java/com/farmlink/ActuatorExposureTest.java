package com.farmlink;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class ActuatorExposureTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;

  @Test
  @DisplayName("GET /actuator/health는 200이고 status가 UP이다")
  void health() throws Exception {
    mockMvc
        .perform(get("/actuator/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/actuator/env", "/actuator/beans"})
  @DisplayName("ADMIN 세션이 노출하지 않은 actuator 엔드포인트를 부르면 403 FORBIDDEN이다")
  void notExposedEndpointsAreForbidden(String path) throws Exception {
    mockMvc
        .perform(get(path).with(user("admin").roles("ADMIN")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }
}
