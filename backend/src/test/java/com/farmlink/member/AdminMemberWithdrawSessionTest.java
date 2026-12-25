package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.test.web.servlet.MockMvc;

class AdminMemberWithdrawSessionTest extends SpyBeansIntegrationTestBase {

  private static final String ADMIN_EMAIL = "wdsession-admin@farm.com";
  private static final String USER_EMAIL = "wdsession-user@farm.com";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired SessionRegistry sessionRegistry;

  private long userId;
  private MockHttpSession admin;
  private MockHttpSession user;

  @BeforeEach
  void setUp() throws Exception {
    cleanRows();
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    userId = MemberFixture.insert(jdbc, passwordEncoder, USER_EMAIL, "USER", "ACTIVE");
    admin = login(ADMIN_EMAIL);
    user = login(USER_EMAIL);
  }

  @AfterEach
  void cleanUp() {
    cleanRows();
  }

  private void cleanRows() {
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN"
            + " (SELECT id FROM member WHERE email IN (?, ?) OR id = ?)",
        ADMIN_EMAIL,
        USER_EMAIL,
        userId);
    jdbc.update(
        "DELETE FROM member WHERE email IN (?, ?) OR email = ?",
        ADMIN_EMAIL,
        USER_EMAIL,
        "withdrawn_" + userId + "@deleted.local");
  }

  @Test
  @DisplayName("[MEM-06] 탈퇴 처리가 커밋되면 대상의 로그인 세션은 401 UNAUTHORIZED이고 처리한 관리자 세션은 그대로 200이다")
  void expiresTargetSessionsOnly() throws Exception {
    mockMvc.perform(get("/api/members/me").session(user)).andExpect(status().isOk());
    assertThat(expiredOf(user)).isFalse();

    mockMvc
        .perform(
            withToken(post("/api/admin/members/" + userId + "/withdraw"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}"))
        .andExpect(status().isOk());

    assertThat(expiredOf(user)).isTrue();
    assertThat(expiredOf(admin)).isFalse();
    mockMvc
        .perform(get("/api/members/me").session(user))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    mockMvc
        .perform(sameOrigin(get("/api/admin/members/" + userId)).session(admin))
        .andExpect(status().isOk());
    assertThat(jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, userId))
        .isEqualTo("WITHDRAWN");
  }

  private boolean expiredOf(MockHttpSession session) {
    return sessionRegistry.getSessionInformation(session.getId()).isExpired();
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
