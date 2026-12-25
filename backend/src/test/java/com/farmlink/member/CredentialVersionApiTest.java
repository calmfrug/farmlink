package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class CredentialVersionApiTest extends SpyBeansIntegrationTestBase {

  private static final String EMAIL = "credential@farm.com";
  private static final String ADMIN_EMAIL = "credential-admin@farm.com";
  private static final String ME = "/api/members/me";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private final ExecutorService executor = Executors.newSingleThreadExecutor();
  private long memberId;

  @BeforeEach
  void insertMember() {
    memberId = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
  }

  @AfterEach
  void cleanUp() throws InterruptedException {
    executor.shutdownNow();
    executor.awaitTermination(10, TimeUnit.SECONDS);
    jdbc.update("DELETE FROM member_history WHERE member_id = ?", memberId);
    jdbc.update("DELETE FROM member WHERE email IN (?, ?) OR id = ?", EMAIL, ADMIN_EMAIL, memberId);
  }

  @Test
  @DisplayName("[MEM-11] 로그인이 세션을 만들기 직전에 임시 비밀번호가 발급되면 그 세션 요청은 401 UNAUTHORIZED다")
  void loginRacingReset() throws Exception {
    MockHttpSession admin = login(ADMIN_EMAIL, "ADMIN");
    doAnswer(
            invocation -> {
              executor.submit(() -> resetPassword(admin).andExpect(status().isOk())).get();
              return invocation.callRealMethod();
            })
        .when(loginSessionHandler)
        .establish(argThat(member -> member.id() == memberId), any(), any());

    MockHttpSession session = login(EMAIL, null);

    expectUnauthorized(session);
  }

  @Test
  @DisplayName("[MEM-11] 임시 비밀번호를 발급할 때 세션 만료가 실패해도 그 회원의 기존 세션 요청은 401 UNAUTHORIZED다")
  void resetWithoutExpiry() throws Exception {
    MockHttpSession session = login(EMAIL, null);
    MockHttpSession admin = login(ADMIN_EMAIL, "ADMIN");
    doNothing().when(expirer).expireAllSessions(memberId);

    resetPassword(admin).andExpect(status().isOk());

    expectUnauthorized(session);
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호를 바꿀 때 다른 세션 만료가 실패해도 그 세션 요청은 401 UNAUTHORIZED다")
  void changeWithoutExpiry() throws Exception {
    MockHttpSession other = login(EMAIL, null);
    MockHttpSession current = login(EMAIL, null);
    doNothing().when(expirer).expireOtherSessions(eq(memberId), anyString());

    send(
            patch(ME + "/password"),
            "{\"currentPassword\":\"%s\",\"newPassword\":\"newfarm5678\"}".formatted(PASSWORD),
            current)
        .andExpect(status().isNoContent());

    expectUnauthorized(other);
  }

  @Test
  @DisplayName("[MEM-11] 비밀번호를 바꾸거나 임시 비밀번호를 발급하면 credential_version이 1씩 오른다")
  void versionIncrements() throws Exception {
    MockHttpSession current = login(EMAIL, null);
    send(
            patch(ME + "/password"),
            "{\"currentPassword\":\"%s\",\"newPassword\":\"newfarm5678\"}".formatted(PASSWORD),
            current)
        .andExpect(status().isNoContent());

    resetPassword(login(ADMIN_EMAIL, "ADMIN")).andExpect(status().isOk());

    assertThat(
            jdbc.queryForObject(
                "SELECT credential_version FROM member WHERE id = ?", Integer.class, memberId))
        .isEqualTo(2);
  }

  private void expectUnauthorized(MockHttpSession session) throws Exception {
    mockMvc
        .perform(get(ME).session(session))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  private ResultActions resetPassword(MockHttpSession admin) throws Exception {
    return send(
        post("/api/admin/members/" + memberId + "/reset-password"),
        "{\"reason\":\"전화로 요청함\"}",
        admin);
  }

  private MockHttpSession login(String email, String insertAs) throws Exception {
    if (insertAs != null) {
      MemberFixture.insert(jdbc, passwordEncoder, email, insertAs, "ACTIVE");
    }
    return (MockHttpSession)
        send(
                post("/api/auth/login"),
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD),
                new MockHttpSession())
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }

  private ResultActions send(
      MockHttpServletRequestBuilder request, String body, MockHttpSession session)
      throws Exception {
    return mockMvc.perform(
        withToken(request).session(session).contentType(MediaType.APPLICATION_JSON).content(body));
  }
}
