package com.farmlink;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

  @Test
  @DisplayName("GET /actuator/env는 200이 아니다")
  void envNotExposed() throws Exception {
    int status = mockMvc.perform(get("/actuator/env")).andReturn().getResponse().getStatus();

    org.assertj.core.api.Assertions.assertThat(status).isNotEqualTo(200);
  }

  @Test
  @DisplayName("GET /actuator/beans는 200이 아니다")
  void beansNotExposed() throws Exception {
    int status = mockMvc.perform(get("/actuator/beans")).andReturn().getResponse().getStatus();

    org.assertj.core.api.Assertions.assertThat(status).isNotEqualTo(200);
  }
}
