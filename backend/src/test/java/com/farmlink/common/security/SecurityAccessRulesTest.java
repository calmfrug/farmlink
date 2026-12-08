package com.farmlink.common.security;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Import(SecurityAccessRulesTest.Probe.class)
class SecurityAccessRulesTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;

  static Stream<Arguments> publicRequests() {
    return Stream.of(
        Arguments.of(HttpMethod.GET, "/api/jobs"),
        Arguments.of(HttpMethod.GET, "/api/jobs/12"),
        Arguments.of(HttpMethod.GET, "/api/files/7"),
        Arguments.of(HttpMethod.GET, "/api/codes/REGION"),
        Arguments.of(HttpMethod.GET, "/api/auth/csrf"),
        Arguments.of(HttpMethod.POST, "/api/auth/signup"),
        Arguments.of(HttpMethod.POST, "/api/auth/login"),
        Arguments.of(HttpMethod.GET, "/actuator/health"));
  }

  @ParameterizedTest(name = "{0} {1}")
  @MethodSource("publicRequests")
  @DisplayName("비로그인이 공개 엔드포인트를 부르면 401이 아니다")
  void publicEndpointsAreNot401(HttpMethod method, String path) throws Exception {
    MockHttpServletRequestBuilder request =
        method == HttpMethod.POST ? withToken(post(path)) : get(path);

    int status = mockMvc.perform(request).andReturn().getResponse().getStatus();

    assertThat(status).isNotEqualTo(401);
  }

  @Test
  @DisplayName("비로그인이 공통코드를 조회하면 200이다")
  void anonymousReadsCodes() throws Exception {
    mockMvc.perform(get("/api/codes/REGION")).andExpect(status().isOk());
  }

  @ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(
      strings = {"/api/codes/REGION", "/actuator/health"})
  @DisplayName("비로그인이 공개 GET 경로를 HEAD로 부르면 200이다")
  void anonymousHeadOnPublicGetIsOk(String path) throws Exception {
    mockMvc.perform(head(path)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("비로그인이 보호된 GET 경로를 HEAD로 부르면 401이다")
  void anonymousHeadOnProtectedGetIs401() throws Exception {
    mockMvc.perform(head("/api/members/me")).andExpect(status().isUnauthorized());
  }

  @ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = {"/api/jobs/mine", "/api/jobs/abc"})
  @DisplayName("비로그인이 숫자가 아닌 공고 경로를 부르면 401 UNAUTHORIZED다")
  void nonNumericJobPathIsProtected(String path) throws Exception {
    mockMvc
        .perform(get(path))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("비로그인이 보호된 GET을 부르면 401 UNAUTHORIZED JSON이고 X-Request-Id가 있다")
  void anonymousProtectedGet() throws Exception {
    mockMvc
        .perform(get("/api/applications/mine"))
        .andExpect(status().isUnauthorized())
        .andExpect(header().exists("X-Request-Id"))
        .andExpect(content().contentTypeCompatibleWith("application/json"))
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @Test
  @DisplayName("USER 세션이 /api/admin/** 경로를 부르면 403 FORBIDDEN이다")
  void userOnAdminPath() throws Exception {
    mockMvc
        .perform(get("/api/admin/ping").with(user("member").roles("USER")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("ADMIN 세션이 USER 전용 경로를 부르면 403 FORBIDDEN이다")
  void adminOnUserOnlyPath() throws Exception {
    mockMvc
        .perform(get("/api/applications/mine").with(user("member").roles("ADMIN")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("비로그인이 없는 /api/x 경로를 부르면 401 UNAUTHORIZED다")
  void anonymousUnknownApiPath() throws Exception {
    mockMvc.perform(get("/api/x")).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("USER 세션이 없는 /api/x 경로를 부르면 404 NOT_FOUND다")
  void userUnknownApiPath() throws Exception {
    mockMvc
        .perform(get("/api/x").with(user("member").roles("USER")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("USER 세션이 없는 /api/admin/x 경로를 부르면 403 FORBIDDEN이다")
  void userUnknownAdminPath() throws Exception {
    mockMvc
        .perform(get("/api/admin/x").with(user("member").roles("USER")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("비로그인이 없는 GET /api/codes/a/b 경로를 부르면 404 NOT_FOUND다")
  void anonymousUnknownCodesPath() throws Exception {
    mockMvc
        .perform(get("/api/codes/a/b"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("비로그인이 GET만 있는 보호 경로를 토큰과 함께 PUT하면 401 UNAUTHORIZED다")
  void anonymousPutOnGetOnlyPath() throws Exception {
    mockMvc
        .perform(withToken(put("/api/applications/mine")))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("USER 세션이 GET만 있는 경로를 토큰과 함께 PUT하면 405 METHOD_NOT_ALLOWED와 Allow 헤더다")
  void userPutOnGetOnlyPath() throws Exception {
    mockMvc
        .perform(withToken(put("/api/applications/mine")).with(user("member").roles("USER")))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(header().string("Allow", containsString("GET")))
        .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
  }

  @Test
  @DisplayName("비로그인이 GET /actuator/health를 부르면 200이다")
  void anonymousHealth() throws Exception {
    mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
  }

  @Test
  @DisplayName("비로그인이 /api 밖의 규칙에 없는 경로를 부르면 401 UNAUTHORIZED다")
  void outsideApiDenyAllAnonymous() throws Exception {
    mockMvc
        .perform(get("/foo"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("USER가 /api 밖의 규칙에 없는 경로를 부르면 403 FORBIDDEN이다")
  void outsideApiDenyAllUser() throws Exception {
    mockMvc
        .perform(get("/foo").with(user("member").roles("USER")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("비로그인이 GET /v3/api-docs를 부르면 401이다")
  void apiDocsAnonymous() throws Exception {
    mockMvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("USER가 GET /v3/api-docs를 부르면 403이다")
  void apiDocsUser() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs").with(user("member").roles("USER")))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("ADMIN이 GET /v3/api-docs를 부르면 200이고 openapi 문서다")
  void apiDocsAdmin() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs").with(user("member").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("\"openapi\"")));
  }

  @Test
  @DisplayName("직접 요청한 /error는 비로그인에게 401이다")
  void directErrorRequestIsDenied() throws Exception {
    mockMvc.perform(get("/error")).andExpect(status().isUnauthorized());
  }

  @TestComponent
  @RestController
  static class Probe {
    @GetMapping("/api/jobs")
    String jobs() {
      return "ok";
    }

    @GetMapping("/api/jobs/{id}")
    String job(@PathVariable String id) {
      return "ok";
    }

    @GetMapping("/api/jobs/mine")
    String mine() {
      return "ok";
    }

    @GetMapping("/api/files/{id}")
    String file(@PathVariable String id) {
      return "ok";
    }

    @GetMapping("/api/admin/ping")
    String admin() {
      return "ok";
    }

    @GetMapping("/api/applications/mine")
    String applicationsMine() {
      return "ok";
    }
  }
}
