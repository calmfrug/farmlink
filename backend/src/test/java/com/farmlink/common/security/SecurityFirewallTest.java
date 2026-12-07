package com.farmlink.common.security;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

class SecurityFirewallTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;

  private static void assertInvalidInput(ResultActions result) throws Exception {
    result
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith("application/json"))
        .andExpect(header().exists("X-Request-Id"))
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/jobs;jsessionid=1",
        "/api/jobs%5Cx",
        "/api/jobs%5cx",
        "/api/jobs%2ex",
        "/api/jobs%2Ex",
        "/api/jobs%25x",
        "/api/../jobs",
        "/api//jobs",
        "/api/jobs%00x"
      })
  @DisplayName("이상 경로는 400 INVALID_INPUT이고 fieldErrors가 빈 배열이다")
  void abnormalPaths(String path) throws Exception {
    assertInvalidInput(mockMvc.perform(get(URI.create(path))));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/api/..;/actuator/health", "/api/..;/v3/api-docs"})
  @DisplayName("세미콜론이 든 우회 경로는 400 INVALID_INPUT이고 fieldErrors가 빈 배열이다")
  void semicolonBypassPaths(String path) throws Exception {
    assertInvalidInput(mockMvc.perform(get(URI.create(path))));
  }

  @Test
  @DisplayName("비출력 문자가 든 경로는 400 INVALID_INPUT이다")
  void nonPrintableCharacter() throws Exception {
    assertInvalidInput(
        mockMvc.perform(
            get("/api/jobs")
                .with(r -> {
                  r.setRequestURI("/api/jobs/a\u0001b");
                  return r;
                })));
  }

  @Test
  @DisplayName("표준이 아닌 HTTP 메서드 이름은 400 INVALID_INPUT이다")
  void nonStandardMethod() throws Exception {
    assertInvalidInput(mockMvc.perform(request(HttpMethod.valueOf("FOO"), "/api/jobs")));
  }

  @Test
  @DisplayName("허용 목록 밖 Host는 400 INVALID_INPUT이다")
  void disallowedHost() throws Exception {
    assertInvalidInput(mockMvc.perform(get("/api/jobs").header("Host", "evil.example.com")));
  }

  @Test
  @DisplayName("허용 목록 Host에 포트를 붙인 요청은 Host 때문에 거절되지 않는다")
  void allowedHostWithPort() throws Exception {
    mockMvc
        .perform(get("/api/auth/csrf").header("Host", "localhost:3000"))
        .andExpect(status().isOk());
  }
}
