package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.security.LoginMember;
import com.farmlink.member.dto.MemberInputRules;
import com.farmlink.member.service.PasswordAttemptLimiter;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ProtectedProbe;
import com.farmlink.support.SecurityTestSupport;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

@Import(ProtectedProbe.class)
class LoginApiTest extends IntegrationTestBase {

  private static final String EMAIL = "kim@farm.com";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String BAD_CREDENTIALS = "이메일 또는 비밀번호가 올바르지 않습니다.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired SessionRegistry sessionRegistry;
  @Autowired Environment environment;
  @Autowired PasswordAttemptLimiter attemptLimiter;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM member WHERE email IN (?, ?)", EMAIL, "admin@farm.com");
    jdbc.update("DELETE FROM member WHERE email LIKE 'withdrawn-%@deleted.invalid'");
    for (String email :
        new String[] {EMAIL, "admin@farm.com", "nobody@farm.com", "a".repeat(100)}) {
      attemptLimiter.clear(email, null);
    }
  }

  @Test
  @DisplayName("[MEM-02] ACTIVE USER가 올바른 비밀번호로 로그인하면 200 MemberMe이고 인증된 세션이 생긴다")
  void loginSucceeds() throws Exception {
    long id = insert(EMAIL, "USER", "ACTIVE");

    MvcResult result =
        login(EMAIL, PASSWORD)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(id))
            .andExpect(jsonPath("$.email").value(EMAIL))
            .andExpect(jsonPath("$.memberType").value("USER"))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.gradeCode").value("SPROUT"))
            .andExpect(jsonPath("$.gradeName").value("새싹"))
            .andExpect(jsonPath("$.password").doesNotExist())
            .andReturn();

    MockHttpSession session = session(result);
    SecurityContext context =
        (SecurityContext)
            session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
    assertThat(context.getAuthentication().getPrincipal())
        .isEqualTo(new LoginMember(id, "USER", 0, false, false));
  }

  @Test
  @DisplayName("[MEM-02] 로그인한 세션으로 보호된 테스트 경로를 부르면 통과한다")
  void loggedInSessionPassesProtectedPath() throws Exception {
    insert(EMAIL, "USER", "ACTIVE");
    MockHttpSession session = session(login(EMAIL, PASSWORD).andReturn());

    mockMvc.perform(get(ProtectedProbe.PATH).session(session)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-02] 로그인 전 세션이 있으면 로그인 뒤 세션 id가 바뀐다(세션 고정 방지)")
  void loginChangesSessionId() throws Exception {
    insert(EMAIL, "USER", "ACTIVE");
    MockHttpSession before = new MockHttpSession();
    String beforeId = before.getId();

    MvcResult result =
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .session(before)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json(body(EMAIL, PASSWORD))))
            .andExpect(status().isOk())
            .andReturn();

    assertThat(session(result).getId()).isNotEqualTo(beforeId);
  }

  @Test
  @DisplayName("[MEM-02] 로그인하면 로그인 전 CSRF 토큰을 버리고 새 XSRF-TOKEN 쿠키를 준다")
  void loginRotatesCsrfToken() throws Exception {
    insert(EMAIL, "USER", "ACTIVE");

    var cookies = login(EMAIL, PASSWORD).andReturn().getResponse().getCookies();

    // 저장소가 옛 쿠키를 지우는 쿠키(빈 값)를 먼저 쓰고 새 토큰 쿠키를 쓴다. 마지막 값이 브라우저에 남는다.
    var xsrf =
        java.util.Arrays.stream(cookies).filter(c -> c.getName().equals("XSRF-TOKEN")).toList();
    assertThat(xsrf).isNotEmpty();
    String issued = xsrf.getLast().getValue();
    assertThat(issued).isNotBlank().isNotEqualTo(SecurityTestSupport.TOKEN);
  }

  @Test
  @DisplayName("[MEM-02] 로그인에 성공하면 SessionRegistry에서 회원 id로 그 세션을 찾을 수 있다")
  void loginRegistersSession() throws Exception {
    long id = insert(EMAIL, "USER", "ACTIVE");

    MockHttpSession session = session(login(EMAIL, PASSWORD).andReturn());

    var sessionIds =
        sessionRegistry.getAllPrincipals().stream()
            .filter(p -> p instanceof LoginMember m && m.id() == id)
            .flatMap(p -> sessionRegistry.getAllSessions(p, false).stream())
            .map(s -> s.getSessionId())
            .toList();
    assertThat(sessionIds).containsExactly(session.getId());
  }

  @Test
  @DisplayName("[MEM-02] 대문자와 앞뒤 공백이 섞인 이메일도 정규화해 로그인한다")
  void emailIsNormalizedOnLogin() throws Exception {
    insert(EMAIL, "USER", "ACTIVE");

    login(" KIM@Farm.com ", PASSWORD).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-02] 틀린 비밀번호로 로그인하면 401 UNAUTHORIZED다")
  void wrongPassword() throws Exception {
    insert(EMAIL, "USER", "ACTIVE");

    expectBadCredentials(login(EMAIL, "wrong1234"));
  }

  @Test
  @DisplayName("[MEM-02] 공백만 있는 비밀번호는 400이 아니라 비밀번호 불일치 401이다")
  void blankPasswordIsMismatch() throws Exception {
    insert(EMAIL, "USER", "ACTIVE");

    expectBadCredentials(login(EMAIL, "   "));
  }

  @Test
  @DisplayName("[MEM-02] 없는 이메일로 로그인하면 401이고 message가 틀린 비밀번호 응답과 같다")
  void unknownEmail() throws Exception {
    expectBadCredentials(login("nobody@farm.com", PASSWORD));
  }

  @Test
  @DisplayName("[MEM-02] 탈퇴 회원(이메일 비식별 처리)은 탈퇴 전 이메일로 로그인하면 401이다")
  void withdrawnMember() throws Exception {
    long id = insert(EMAIL, "USER", "ACTIVE");
    jdbc.update(
        "UPDATE member SET status = 'WITHDRAWN', email = ? WHERE id = ?",
        "withdrawn-" + id + "@deleted.invalid",
        id);

    expectBadCredentials(login(EMAIL, PASSWORD));
  }

  @Test
  @DisplayName("[MEM-02] 이메일이 남아 있는 WITHDRAWN 행도 401이다")
  void withdrawnStatusWithEmail() throws Exception {
    insert(EMAIL, "USER", "WITHDRAWN");

    expectBadCredentials(login(EMAIL, PASSWORD));
  }

  @Test
  @DisplayName("[MEM-02] 정지 회원이 올바른 비밀번호로 로그인하면 403 ACCOUNT_SUSPENDED이고 세션이 없다")
  void suspendedWithCorrectPassword() throws Exception {
    insert(EMAIL, "USER", "SUSPENDED");

    MvcResult result =
        login(EMAIL, PASSWORD)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"))
            .andReturn();
    assertThat(result.getRequest().getSession(false)).isNull();
  }

  @Test
  @DisplayName("[MEM-02] 정지 회원이 틀린 비밀번호로 로그인하면 401 UNAUTHORIZED다")
  void suspendedWithWrongPassword() throws Exception {
    insert(EMAIL, "USER", "SUSPENDED");

    expectBadCredentials(login(EMAIL, "wrong1234"));
  }

  @Test
  @DisplayName("[MEM-02] ADMIN이 로그인하면 200이고 gradeCode·gradeName이 null이다")
  void adminLogin() throws Exception {
    insert("admin@farm.com", "ADMIN", "ACTIVE");

    login("admin@farm.com", PASSWORD)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.memberType").value("ADMIN"))
        .andExpect(jsonPath("$.gradeCode").value(nullValue()))
        .andExpect(jsonPath("$.gradeName").value(nullValue()));
  }

  @Test
  @DisplayName("[MEM-02] email 또는 password가 없으면 400 INVALID_INPUT이다")
  void missingFields() throws Exception {
    Map<String, String> body = new LinkedHashMap<>();

    perform(body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(
            jsonPath("$.fieldErrors[*].field").value(containsInAnyOrder("email", "password")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(everyItem(is(REQUIRED))));
    perform(body(EMAIL, ""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[*].field").value(containsInAnyOrder("password")));
    perform(body("   ", PASSWORD))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[*].field").value(containsInAnyOrder("email")));
  }

  @Test
  @DisplayName("[MEM-02] 100자를 넘는 이메일로 로그인하면 400 INVALID_INPUT(field email)이고 100자는 비밀번호를 판정한다")
  void emailLengthLimit() throws Exception {
    login("a".repeat(101), PASSWORD)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("email"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MemberInputRules.EMAIL_MESSAGE));

    expectBadCredentials(login("a".repeat(100), PASSWORD));
  }

  @Test
  @DisplayName("[MEM-02] 64자를 넘는 비밀번호로 로그인하면 400 INVALID_INPUT(field password)이고 64자는 비밀번호를 판정한다")
  void passwordLengthLimit() throws Exception {
    login("nobody@farm.com", "a".repeat(65))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("password"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("비밀번호는 64자 이하로 입력하세요."));

    expectBadCredentials(login("nobody@farm.com", "a".repeat(64)));
  }

  @Test
  @DisplayName("[MEM-02] JSON 문자열 하나가 16,384자를 넘으면 읽기를 멈추고 fieldErrors 없는 400 INVALID_INPUT이다")
  void jsonStringLengthLimit() throws Exception {
    login("nobody@farm.com", "a".repeat(16_385))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(0));

    login("nobody@farm.com", "a".repeat(16_384))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("password"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("비밀번호는 64자 이하로 입력하세요."));
  }

  @Test
  @DisplayName("[MEM-02] 로그인한 세션이 토큰을 넣어 로그아웃하면 204이고 같은 세션의 보호 경로 요청은 401이다")
  void logoutAfterLogin() throws Exception {
    insert(EMAIL, "USER", "ACTIVE");
    MockHttpSession session = session(login(EMAIL, PASSWORD).andReturn());

    mockMvc
        .perform(withToken(post("/api/auth/logout")).session(session))
        .andExpect(status().isNoContent());

    expectUnauthorized(session);
  }

  @Test
  @DisplayName("[MEM-02] 세션 유휴 만료 설정값은 30분이다")
  void sessionIdleTimeout() {
    assertThat(environment.getProperty("server.servlet.session.timeout", Duration.class))
        .isEqualTo(Duration.ofMinutes(30));
  }

  @Test
  @DisplayName("[MEM-02] 로그인한 세션이 무효화되면(유휴 만료와 같은 효과) 그 세션으로 요청하면 401이다")
  void invalidatedSession() throws Exception {
    insert(EMAIL, "USER", "ACTIVE");
    MockHttpSession session = session(login(EMAIL, PASSWORD).andReturn());

    session.invalidate();

    expectUnauthorized(session);
  }

  private long insert(String email, String memberType, String status) {
    return MemberFixture.insert(jdbc, passwordEncoder, email, memberType, status);
  }

  private ResultActions login(String email, String password) throws Exception {
    return perform(body(email, password));
  }

  private ResultActions perform(Map<String, String> body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/auth/login"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json(body)));
  }

  private void expectBadCredentials(ResultActions actions) throws Exception {
    actions
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.message").value(BAD_CREDENTIALS));
  }

  private void expectUnauthorized(MockHttpSession session) throws Exception {
    mockMvc
        .perform(get(ProtectedProbe.PATH).session(session))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  private static MockHttpSession session(MvcResult result) {
    MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
    assertThat(session).isNotNull();
    return session;
  }

  private static Map<String, String> body(String email, String password) {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("email", email);
    body.put("password", password);
    return body;
  }

  private static String json(Map<String, String> body) {
    return JsonMapper.shared().writeValueAsString(body);
  }
}
