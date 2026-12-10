package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class MemberWithdrawSessionTest extends IntegrationTestBase {

  private static final String EMAIL = "withdraw-session@farm.com";
  private static final String OTHER_EMAIL = "withdraw-session-other@farm.com";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired SessionRegistry sessionRegistry;

  private long memberId;

  @BeforeEach
  void setUp() {
    memberId = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    MemberFixture.insert(jdbc, passwordEncoder, OTHER_EMAIL, "USER", "ACTIVE");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM member WHERE id = ? OR email = ?", memberId, OTHER_EMAIL);
  }

  @Test
  @DisplayName("[MEM-04] 탈퇴가 커밋되면 같은 회원의 다른 세션은 만료 표시되고 그 세션으로 요청하면 401 UNAUTHORIZED다")
  void otherSessionOfSameMemberIsExpired() throws Exception {
    MockHttpSession other = login(EMAIL);
    MockHttpSession otherMember = login(OTHER_EMAIL);
    MockHttpSession current = login(EMAIL);

    mockMvc
        .perform(
            withToken(delete("/api/members/me"))
                .session(current)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"%s\"}".formatted(PASSWORD)))
        .andExpect(status().isNoContent());

    assertThat(
            jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, memberId))
        .isEqualTo("WITHDRAWN");
    assertThat(sessionRegistry.getSessionInformation(otherMember.getId()).isExpired()).isFalse();
    assertThat(sessionRegistry.getSessionInformation(other.getId()).isExpired()).isTrue();
    mockMvc
        .perform(get("/api/members/me").session(other))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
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
