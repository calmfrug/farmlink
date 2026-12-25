package com.farmlink.common.security;

import static com.farmlink.support.SecurityTestSupport.TOKEN;
import static com.farmlink.support.SecurityTestSupport.session;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

@Import(SecurityCsrfLogoutTest.Probe.class)
class SecurityCsrfLogoutTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;

  @Test
  @DisplayName("GET /api/auth/csrf는 200이고 headerName X-XSRF-TOKEN과 비어 있지 않은 token을 준다")
  void csrfEndpointBody() throws Exception {
    mockMvc
        .perform(get("/api/auth/csrf"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.headerName").value("X-XSRF-TOKEN"))
        .andExpect(jsonPath("$.token").isNotEmpty());
  }

  @Test
  @DisplayName("GET /api/auth/csrf의 XSRF-TOKEN 쿠키는 HttpOnly가 없고 Path=/다")
  void csrfEndpointCookie() throws Exception {
    MockHttpServletResponse response =
        mockMvc.perform(get("/api/auth/csrf")).andReturn().getResponse();

    String cookie = xsrfSetCookie(response);
    assertThat(cookie).doesNotContain("HttpOnly").contains("Path=/");
  }

  @Test
  @DisplayName("USER 세션이 토큰 없이 POST하면 403 CSRF_INVALID다")
  void postWithoutToken() throws Exception {
    mockMvc
        .perform(post("/api/applications").with(user("member").roles("USER")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @Test
  @DisplayName("USER 세션이 쿠키와 다른 X-XSRF-TOKEN으로 POST하면 403 CSRF_INVALID다")
  void postWithMismatchedToken() throws Exception {
    mockMvc
        .perform(
            post("/api/applications")
                .with(user("member").roles("USER"))
                .cookie(new Cookie("XSRF-TOKEN", TOKEN))
                .header("X-XSRF-TOKEN", "other"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
  }

  @Test
  @DisplayName("USER 세션이 /api/auth/csrf로 받은 토큰을 헤더에 넣어 POST하면 통과한다")
  void postWithIssuedToken() throws Exception {
    MockHttpServletResponse issued =
        mockMvc.perform(get("/api/auth/csrf")).andReturn().getResponse();
    String token =
        JsonMapper.builder().build().readTree(issued.getContentAsString()).get("token").asString();
    Cookie cookie = issued.getCookie("XSRF-TOKEN");
    assertThat(cookie).isNotNull();

    mockMvc
        .perform(
            post("/api/applications")
                .with(user("member").roles("USER"))
                .cookie(cookie)
                .header("X-XSRF-TOKEN", token))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("헤더 없이 _csrf 파라미터로만 맞는 토큰을 보내면 403 CSRF_INVALID다")
  void postWithTokenParameterOnly() throws Exception {
    mockMvc
        .perform(
            post("/api/applications")
                .with(user("member").roles("USER"))
                .cookie(new Cookie("XSRF-TOKEN", TOKEN))
                .param("_csrf", TOKEN))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
  }

  @Test
  @DisplayName("비로그인이 토큰 없이 보호된 POST를 부르면 403 CSRF_INVALID다")
  void anonymousPostWithoutToken() throws Exception {
    mockMvc
        .perform(post("/api/applications"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
  }

  @Test
  @DisplayName("세션 없음과 유효한 토큰으로 POST /api/auth/logout하면 204다")
  void logoutWithoutSession() throws Exception {
    mockMvc.perform(withToken(post("/api/auth/logout"))).andExpect(status().isNoContent());
  }

  @Test
  @DisplayName("토큰 없이 POST /api/auth/logout하면 403 CSRF_INVALID다")
  void logoutWithoutToken() throws Exception {
    mockMvc
        .perform(post("/api/auth/logout"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
  }

  @Test
  @DisplayName("USER 세션이 로그아웃하면 204와 JSESSIONID 삭제 쿠키가 온다")
  void logoutClearsSessionCookie() throws Exception {
    MockHttpServletResponse response = logout(session("USER"));

    assertThat(response.getStatus()).isEqualTo(204);
    assertThat(response.getHeaders("Set-Cookie"))
        .filteredOn(c -> c.startsWith("JSESSIONID="))
        .singleElement()
        .satisfies(c -> assertThat(c).contains("Max-Age=0"));
  }

  @Test
  @DisplayName("USER 세션이 로그아웃하면 XSRF-TOKEN 삭제 쿠키가 한 번만 온다")
  void logoutClearsXsrfCookieOnce() throws Exception {
    MockHttpServletResponse response = logout(session("USER"));

    assertThat(response.getStatus()).isEqualTo(204);
    assertThat(response.getHeaders("Set-Cookie"))
        .filteredOn(c -> c.startsWith("XSRF-TOKEN="))
        .singleElement()
        .satisfies(c -> assertThat(c).contains("Max-Age=0"));
  }

  @Test
  @DisplayName("로그아웃한 세션으로 보호 경로를 부르면 401 UNAUTHORIZED다")
  void logoutInvalidatesSession() throws Exception {
    MockHttpSession session = session("USER");
    mockMvc.perform(get("/api/probe/protected").session(session)).andExpect(status().isOk());
    logout(session);

    mockMvc
        .perform(get("/api/probe/protected").session(session))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  private MockHttpServletResponse logout(MockHttpSession session) throws Exception {
    return mockMvc
        .perform(withToken(post("/api/auth/logout")).session(session))
        .andReturn()
        .getResponse();
  }

  private static String xsrfSetCookie(MockHttpServletResponse response) {
    return response.getHeaders("Set-Cookie").stream()
        .filter(c -> c.startsWith("XSRF-TOKEN="))
        .findFirst()
        .orElseThrow();
  }

  @TestComponent
  @RestController
  static class Probe {
    @PostMapping("/api/applications")
    String post() {
      return "ok";
    }

    @GetMapping("/api/probe/protected")
    String mine() {
      return "ok";
    }
  }
}
