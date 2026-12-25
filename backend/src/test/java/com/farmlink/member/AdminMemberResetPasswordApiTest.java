package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.member.service.MemberAccountService;
import com.farmlink.member.service.PasswordAttemptLimiter;
import com.farmlink.member.service.PasswordAttemptLimiter.Kind;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.PasswordAttempts;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class AdminMemberResetPasswordApiTest extends IntegrationTestBase {

  private static final String REASON = "회원이 비밀번호를 잊었다고 전화로 요청함";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired MemberAccountService accountService;
  @Autowired PasswordAttemptLimiter attemptLimiter;

  private final JsonMapper json = JsonMapper.builder().build();
  private MockHttpSession admin;
  private long adminId;
  private long userId;

  @BeforeEach
  void setUp() throws Exception {
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    userId = MemberFixture.insert(jdbc, passwordEncoder, "user@farm.com", "USER", "ACTIVE");
    admin = session("admin@farm.com");
  }

  @AfterEach
  void clearAttempts() {
    attemptLimiter.clear("user@farm.com", userId);
  }

  @Test
  @DisplayName(
      "[MEM-11] ACTIVE USER에게 reason과 함께 발급하면 200이고 temporaryPassword가 12자 영문 소문자·숫자이며 각각 1자 이상 있다")
  void issuesTemporaryPassword() throws Exception {
    String temporary = issue(userId);

    assertThat(temporary).hasSize(12).matches("[a-z0-9]+").matches(".*[a-z].*").matches(".*\\d.*");
  }

  @Test
  @DisplayName("[MEM-11] 발급 뒤 임시 비밀번호로 로그인하면 200이고 이전 비밀번호로 로그인하면 401 UNAUTHORIZED다")
  void loginWithTemporaryPassword() throws Exception {
    String temporary = issue(userId);

    login("user@farm.com", temporary).andExpect(status().isOk());
    login("user@farm.com", PASSWORD)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[MEM-11] 로그인 실패로 잠긴 회원에게 발급하면 잠금이 풀려 임시 비밀번호로 로그인하면 200이다")
  void resetsLoginLock() throws Exception {
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
      login("user@farm.com", "wrong1234").andExpect(status().isUnauthorized());
    }
    login("user@farm.com", PASSWORD).andExpect(status().isLocked());

    String temporary = issue(userId);

    login("user@farm.com", temporary).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-11] 비밀번호 변경 실패로 잠긴 회원에게 발급하면 비밀번호 변경 잠금이 풀린다")
  void resetsPasswordChangeLock() {
    String subject = String.valueOf(userId);
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
      attemptLimiter.record(Kind.CURRENT_PASSWORD, subject, "127.0.0.1", false);
    }

    accountService.issueTemporaryPassword(userId, new ReasonRequest(REASON), adminId);

    assertThat(attemptLimiter.isLocked(Kind.CURRENT_PASSWORD, subject, "127.0.0.1")).isFalse();
  }

  @Test
  @DisplayName(
      "[MEM-08] 발급 뒤 변경 이력을 조회하면 action PASSWORD_RESET, reason, adminId가 있고 changes는 null이다")
  void recordsHistoryWithoutChanges() throws Exception {
    String temporary = issue(userId);

    mockMvc
        .perform(get("/api/admin/members/" + userId + "/history").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].action").value("PASSWORD_RESET"))
        .andExpect(jsonPath("$.content[0].reason").value(REASON))
        .andExpect(jsonPath("$.content[0].adminId").value((int) adminId))
        .andExpect(jsonPath("$.content[0].changes").value(nullValue()));
    assertThat(
            jdbc.queryForObject(
                "SELECT changes FROM member_history WHERE member_id = ?", String.class, userId))
        .isNull();
    List<String> reasons =
        jdbc.queryForList(
            "SELECT reason FROM member_history WHERE member_id = ?", String.class, userId);
    assertThat(reasons).noneMatch(reason -> reason.contains(temporary));
  }

  @Test
  @DisplayName("[MEM-11] SUSPENDED USER에게 발급하면 200이다")
  void suspendedUserCanBeReset() throws Exception {
    long suspended = MemberFixture.insert(jdbc, passwordEncoder, "s@farm.com", "USER", "SUSPENDED");

    reset(suspended, body(REASON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.temporaryPassword").isString());
    assertThat(passwordEncoder.matches(PASSWORD, passwordOf(suspended))).isFalse();
  }

  @Test
  @DisplayName("[MEM-11] ADMIN 회원이나 WITHDRAWN 회원에게 발급하면 409 INVALID_STATE이고 비밀번호와 이력이 그대로다")
  void adminOrWithdrawnIsRejected() throws Exception {
    long otherAdmin =
        MemberFixture.insert(jdbc, passwordEncoder, "admin2@farm.com", "ADMIN", "ACTIVE");
    long withdrawn = MemberFixture.insert(jdbc, passwordEncoder, "w@farm.com", "USER", "WITHDRAWN");

    for (long id : List.of(otherAdmin, withdrawn)) {
      String before = passwordOf(id);

      reset(id, body(REASON))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("INVALID_STATE"));

      assertThat(passwordOf(id)).isEqualTo(before);
      assertThat(historyCount(id)).isZero();
    }
  }

  @Test
  @DisplayName("[MEM-11] reason이 없거나 비었거나 공백만 있으면 400 INVALID_INPUT이고 field reason 하나이며 비밀번호가 그대로다")
  void reasonRequired() throws Exception {
    String before = passwordOf(userId);

    for (String body : List.of("{}", body(""), body("   "))) {
      reset(userId, body)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("reason")))
          .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));
    }

    assertThat(passwordOf(userId)).isEqualTo(before);
    assertThat(historyCount(userId)).isZero();
  }

  @Test
  @DisplayName("[MEM-11] 없는 회원 id에 발급하면 404 NOT_FOUND다")
  void unknownMember() throws Exception {
    reset(999_999L, body(REASON))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[MEM-11] 로그인한 USER가 발급을 호출하면 403 FORBIDDEN이고 비밀번호가 그대로다")
  void userIsForbidden() throws Exception {
    MockHttpSession user = session("user@farm.com");
    String before = passwordOf(userId);

    mockMvc
        .perform(
            withToken(post("/api/admin/members/" + userId + "/reset-password"))
                .session(user)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(REASON)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(passwordOf(userId)).isEqualTo(before);
  }

  private String issue(long id) throws Exception {
    String response =
        reset(id, body(REASON))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return json.readTree(response).get("temporaryPassword").asString();
  }

  private ResultActions reset(long id, String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members/" + id + "/reset-password"))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions login(String email, String password) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/auth/login"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
  }

  private MockHttpSession session(String email) throws Exception {
    return (MockHttpSession)
        login(email, PASSWORD)
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }

  private static String body(String reason) {
    return "{\"reason\":\"" + reason + "\"}";
  }

  private String passwordOf(long id) {
    return jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, id);
  }

  private int historyCount(long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM member_history WHERE member_id = ?", Integer.class, memberId);
  }
}
