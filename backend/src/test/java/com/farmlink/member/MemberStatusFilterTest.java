package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ProtectedProbe;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** 로그인한 뒤 DB에서 회원 상태를 바꿔 MemberStatusFilter를 본다. 회원은 트랜잭션 롤백으로 되돌린다. */
@Transactional
@Import(ProtectedProbe.class)
class MemberStatusFilterTest extends IntegrationTestBase {

  private static final String EMAIL = "kim@farm.com";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  private long memberId;
  private MockHttpSession session;

  @BeforeEach
  void login() throws Exception {
    memberId = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    session =
        (MockHttpSession)
            mockMvc
                .perform(
                    withToken(post("/api/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn()
                .getRequest()
                .getSession(false);
  }

  @Test
  @DisplayName("ACTIVE 회원의 로그인 세션은 MemberStatusFilter를 통과한다")
  void activePasses() throws Exception {
    mockMvc.perform(get(ProtectedProbe.PATH).session(session)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("로그인 뒤 SUSPENDED로 바뀌면 401이고 세션이 무효화되어 다음 요청도 401이다")
  void suspendedSessionIsInvalidated() throws Exception {
    setStatus("SUSPENDED");

    expectUnauthorized();
    assertThat(session.isInvalid()).isTrue();
    expectUnauthorized();
  }

  @Test
  @DisplayName("로그인 뒤 WITHDRAWN으로 바뀌면 401이다")
  void withdrawnIsRejected() throws Exception {
    setStatus("WITHDRAWN");

    expectUnauthorized();
  }

  @Test
  @DisplayName("로그인 뒤 회원 행이 지워지면 401이다")
  void deletedMemberIsRejected() throws Exception {
    jdbc.update("DELETE FROM member WHERE id = ?", memberId);

    expectUnauthorized();
  }

  @ParameterizedTest
  @ValueSource(strings = {"SUSPENDED", "WITHDRAWN"})
  @DisplayName("공개 경로라도 로그인 세션의 회원이 ACTIVE가 아니면 401이다")
  void publicPathAlsoChecked(String status) throws Exception {
    setStatus(status);

    mockMvc
        .perform(get("/api/codes/REGION").session(session))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("정지된 회원의 옛 세션이 남아 있어도 다른 ACTIVE 회원은 그 세션으로 한 번에 로그인한다")
  void loginWithStaleSuspendedSession() throws Exception {
    setStatus("SUSPENDED");
    long other = MemberFixture.insert(jdbc, passwordEncoder, "lee@farm.com", "USER", "ACTIVE");

    MockHttpSession newSession =
        (MockHttpSession)
            mockMvc
                .perform(
                    withToken(post("/api/auth/login"))
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            "{\"email\":\"lee@farm.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(other))
                .andReturn()
                .getRequest()
                .getSession(false);

    assertThat(session.isInvalid()).isTrue();
    mockMvc.perform(get(ProtectedProbe.PATH).session(newSession)).andExpect(status().isOk());
  }

  private void setStatus(String status) {
    jdbc.update("UPDATE member SET status = ? WHERE id = ?", status, memberId);
  }

  private void expectUnauthorized() throws Exception {
    mockMvc
        .perform(get(ProtectedProbe.PATH).session(session))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }
}
