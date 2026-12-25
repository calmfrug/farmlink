package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.member.service.PasswordAttemptLimiter;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import jakarta.servlet.http.HttpSession;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class TemporaryPasswordApiTest extends IntegrationTestBase {

  private static final String USER_EMAIL = "user@farm.com";
  private static final String NEW_PASSWORD = "newfarm1234";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired PasswordAttemptLimiter attemptLimiter;

  private final JsonMapper json = JsonMapper.builder().build();
  private MockHttpSession admin;
  private long userId;

  @BeforeEach
  void setUp() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    userId = MemberFixture.insert(jdbc, passwordEncoder, USER_EMAIL, "USER", "ACTIVE");
    admin = sessionOf(login("admin@farm.com", PASSWORD).andExpect(status().isOk()));
  }

  @AfterEach
  void clearAttempts() {
    attemptLimiter.clear(USER_EMAIL, userId);
  }

  @Test
  @DisplayName(
      "[MEM-11] 임시 비밀번호로 로그인하면 passwordChangeRequired가 true이고 회원 API는 403 PASSWORD_CHANGE_REQUIRED, 내 정보와 공개 API는 200이다")
  void temporaryPasswordSessionIsRestricted() throws Exception {
    String temporary = issue();

    MockHttpSession user =
        sessionOf(
            login(USER_EMAIL, temporary)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordChangeRequired").value(true)));

    mockMvc
        .perform(get("/api/notifications/unread-count").session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
    mockMvc
        .perform(get("/api/members/me").session(user))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.passwordChangeRequired").value(true));
    mockMvc.perform(get("/api/jobs").session(user)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-11] 임시 비밀번호를 바꾸면 같은 세션으로 회원 API를 쓸 수 있고 변경 필요 표시와 만료 시각이 지워진다")
  void changingPasswordLiftsRestriction() throws Exception {
    String temporary = issue();
    MockHttpSession user = sessionOf(login(USER_EMAIL, temporary).andExpect(status().isOk()));

    changePassword(user, temporary, NEW_PASSWORD).andExpect(status().isNoContent());

    mockMvc
        .perform(get("/api/notifications/unread-count").session(user))
        .andExpect(status().isOk());
    mockMvc
        .perform(get("/api/members/me").session(user))
        .andExpect(jsonPath("$.passwordChangeRequired").value(false));
    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT password_change_required, temporary_password_expires_at FROM member WHERE id = ?",
            userId);
    assertThat(row.get("password_change_required")).isEqualTo(false);
    assertThat(row.get("temporary_password_expires_at")).isNull();
  }

  @Test
  @DisplayName("[MEM-11] 발급하면 변경 필요 표시가 TRUE이고 만료 시각이 채워진다")
  void issuingMarksChangeRequired() throws Exception {
    issue();

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT password_change_required, temporary_password_expires_at FROM member WHERE id = ?",
            userId);
    assertThat(row.get("password_change_required")).isEqualTo(true);
    assertThat(row.get("temporary_password_expires_at")).isNotNull();
  }

  @Test
  @DisplayName(
      "[MEM-11] 만료 시각이 지난 임시 비밀번호로 로그인하면 403 TEMPORARY_PASSWORD_EXPIRED이고 세션에 로그인이 담기지 않으며, 틀린 비밀번호는 401이다")
  void expiredTemporaryPassword() throws Exception {
    String temporary = issue();
    jdbc.update(
        "UPDATE member SET temporary_password_expires_at = '2000-01-01 00:00:00' WHERE id = ?",
        userId);

    MvcResult expired =
        login(USER_EMAIL, temporary)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("TEMPORARY_PASSWORD_EXPIRED"))
            .andReturn();
    HttpSession session = expired.getRequest().getSession(false);
    assertThat(
            session == null
                ? null
                : session.getAttribute(
                    HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY))
        .isNull();

    login(USER_EMAIL, "wrong1234")
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  private String issue() throws Exception {
    String response =
        mockMvc
            .perform(
                withToken(post("/api/admin/members/" + userId + "/reset-password"))
                    .session(admin)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"회원이 비밀번호를 잊었다고 전화로 요청함\"}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return json.readTree(response).get("temporaryPassword").asString();
  }

  private ResultActions login(String email, String password) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/auth/login"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
  }

  private ResultActions changePassword(MockHttpSession session, String current, String next)
      throws Exception {
    return mockMvc.perform(
        withToken(patch("/api/members/me/password"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next)));
  }

  private static MockHttpSession sessionOf(ResultActions login) {
    return (MockHttpSession) login.andReturn().getRequest().getSession(false);
  }
}
