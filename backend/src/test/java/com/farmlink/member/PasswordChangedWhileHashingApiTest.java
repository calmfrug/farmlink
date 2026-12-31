package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.member.service.PasswordAttemptLimiter;
import com.farmlink.member.service.PasswordAttemptLimiter.Kind;
import com.farmlink.support.DeadlockWatch;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.PasswordAttempts;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class PasswordChangedWhileHashingApiTest extends SpyBeansIntegrationTestBase {

  private static final String EMAIL = "hashing@farm.com";
  private static final String ADMIN_EMAIL = "hashing-admin@farm.com";
  private static final String WRONG_PASSWORD = "wrong1234";
  private static final String IP = "127.0.0.1";
  private static final String LOGIN = "/api/auth/login";
  private static final String CHANGE = "/api/members/me/password";
  private static final String ME = "/api/members/me";
  private static final String CHANGE_BODY =
      "{\"currentPassword\":\"%s\",\"newPassword\":\"newfarm5678\"}";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordAttemptLimiter attemptLimiter;

  private final List<Boolean> hashedInTransaction = new ArrayList<>();
  private long memberId;
  private String otherHash;

  @BeforeEach
  void insertMember() {
    memberId = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    otherHash = passwordEncoder.encode("other1234");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update(
        "DELETE FROM member_history WHERE admin_id IN (SELECT id FROM member WHERE email = ?)",
        ADMIN_EMAIL);
    jdbc.update("DELETE FROM member WHERE email IN (?, ?) OR id = ?", EMAIL, ADMIN_EMAIL, memberId);
    attemptLimiter.clear(EMAIL, memberId);
  }

  @Test
  @DisplayName("[MEM-02] 로그인 비밀번호를 계산하는 사이 비밀번호가 바뀌면 맞는 비밀번호여도 409 CONFLICT_RETRY이고 로그인되지 않는다")
  void loginAfterChange() throws Exception {
    changePasswordWhileMatching(PASSWORD);

    expectPasswordChanged(send(post(LOGIN), loginBody(PASSWORD), new MockHttpSession()))
        .andExpect(
            request()
                .sessionAttributeDoesNotExist(
                    HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY));
  }

  @Test
  @DisplayName("[MEM-09] 틀린 비밀번호를 계산하는 사이 비밀번호가 바뀌면 409 CONFLICT_RETRY이고 로그인 실패로 세지 않는다")
  void failedLoginAfterChange() throws Exception {
    changePasswordWhileMatching(WRONG_PASSWORD);

    expectPasswordChanged(send(post(LOGIN), loginBody(WRONG_PASSWORD), new MockHttpSession()));

    assertThat(attemptLimiter.loginStatus(EMAIL).failCount()).isZero();
  }

  @Test
  @DisplayName("[MEM-02] 비밀번호를 계산하는 사이 이름이 바뀌면 로그인 응답은 바뀐 이름이다")
  void loginReturnsCurrentMember() throws Exception {
    doAnswer(
            invocation -> {
              jdbc.update("UPDATE member SET name = '박농부' WHERE id = ?", memberId);
              return invocation.callRealMethod();
            })
        .when(passwordEncoder)
        .matches(eq(PASSWORD), anyString());

    send(post(LOGIN), loginBody(PASSWORD), new MockHttpSession())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("박농부"));
  }

  @Test
  @DisplayName("[MEM-03] 현재 비밀번호를 계산하는 사이 비밀번호가 바뀌면 비밀번호 변경은 409 CONFLICT_RETRY이고 먼저 바뀐 비밀번호가 남는다")
  void changeAfterChange() throws Exception {
    MockHttpSession session = login();
    changePasswordWhileMatching(PASSWORD);

    expectPasswordChanged(send(patch(CHANGE), CHANGE_BODY.formatted(PASSWORD), session));

    assertThat(member()).containsEntry("password", otherHash);
  }

  @Test
  @DisplayName("[MEM-04] 비밀번호를 계산하는 사이 비밀번호가 바뀌면 탈퇴는 409 CONFLICT_RETRY이고 회원은 ACTIVE로 남는다")
  void withdrawAfterChange() throws Exception {
    MockHttpSession session = login();
    changePasswordWhileMatching(PASSWORD);

    expectPasswordChanged(send(delete(ME), "{\"password\":\"%s\"}".formatted(PASSWORD), session));

    assertThat(member()).containsEntry("status", "ACTIVE").containsEntry("email", EMAIL);
  }

  @Test
  @DisplayName("[MEM-03] 틀린 현재 비밀번호를 계산하는 사이 비밀번호가 바뀌면 비밀번호 변경은 409 CONFLICT_RETRY이고 실패로 세지 않는다")
  void failedChangeAfterChange() throws Exception {
    MockHttpSession session = login();
    failUntilOneAttemptLeft();
    changePasswordWhileMatching(WRONG_PASSWORD);

    expectPasswordChanged(send(patch(CHANGE), CHANGE_BODY.formatted(WRONG_PASSWORD), session));

    assertThat(currentPasswordLocked()).isFalse();
  }

  @Test
  @DisplayName("[MEM-04] 틀린 비밀번호를 계산하는 사이 비밀번호가 바뀌면 탈퇴는 409 CONFLICT_RETRY이고 실패로 세지 않는다")
  void failedWithdrawAfterChange() throws Exception {
    MockHttpSession session = login();
    failUntilOneAttemptLeft();
    changePasswordWhileMatching(WRONG_PASSWORD);

    expectPasswordChanged(
        send(delete(ME), "{\"password\":\"%s\"}".formatted(WRONG_PASSWORD), session));

    assertThat(currentPasswordLocked()).isFalse();
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호가 그대로인데 현재 비밀번호가 틀리면 400 INVALID_INPUT이고 실패로 센다")
  void failedChangeWithoutChange() throws Exception {
    MockHttpSession session = login();
    failUntilOneAttemptLeft();

    send(patch(CHANGE), CHANGE_BODY.formatted(WRONG_PASSWORD), session)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("currentPassword"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("현재 비밀번호가 맞지 않습니다."));

    assertThat(currentPasswordLocked()).isTrue();
  }

  @Test
  @DisplayName("[MEM-02] 로그인은 비밀번호를 트랜잭션 밖에서 계산한다")
  void loginHashesOutsideTransaction() throws Exception {
    recordTransactionWhileHashing();

    send(post(LOGIN), loginBody(PASSWORD), new MockHttpSession()).andExpect(status().isOk());

    assertThat(hashedInTransaction).containsExactly(false);
  }

  @Test
  @DisplayName("[MEM-01] 가입은 비밀번호 해시를 트랜잭션 밖에서 만든다")
  void signupHashesOutsideTransaction() throws Exception {
    jdbc.update("DELETE FROM member WHERE id = ?", memberId);
    recordTransactionWhileHashing();

    send(post("/api/auth/signup"), signupBody(), new MockHttpSession())
        .andExpect(status().isCreated());

    assertThat(hashedInTransaction).containsExactly(false);
  }

  @Test
  @DisplayName("[MEM-01] 이미 있는 이메일로 가입하면 409 DUPLICATE이고 비밀번호 해시를 만들지 않는다")
  void duplicateSignupDoesNotHash() throws Exception {
    recordTransactionWhileHashing();

    send(post("/api/auth/signup"), signupBody(), new MockHttpSession())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"));

    assertThat(hashedInTransaction).isEmpty();
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호 변경은 현재 비밀번호 확인과 새 해시 만들기를 트랜잭션 밖에서 한다")
  void changeHashesOutsideTransaction() throws Exception {
    MockHttpSession session = login();
    recordTransactionWhileHashing();

    send(patch(CHANGE), CHANGE_BODY.formatted(PASSWORD), session).andExpect(status().isNoContent());

    assertThat(hashedInTransaction).containsExactly(false, false);
  }

  @Test
  @DisplayName("[MEM-04] 탈퇴는 비밀번호를 트랜잭션 밖에서 계산한다")
  void withdrawHashesOutsideTransaction() throws Exception {
    MockHttpSession session = login();
    recordTransactionWhileHashing();

    send(delete(ME), "{\"password\":\"%s\"}".formatted(PASSWORD), session)
        .andExpect(status().isNoContent());

    assertThat(hashedInTransaction).containsExactly(false);
  }

  @Test
  @DisplayName("[MEM-07] 관리자의 회원 등록은 비밀번호 해시를 트랜잭션 밖에서 만든다")
  void adminCreateHashesOutsideTransaction() throws Exception {
    MockHttpSession admin = loginAsAdmin();
    jdbc.update("DELETE FROM member WHERE id = ?", memberId);
    recordTransactionWhileHashing();

    send(post("/api/admin/members"), adminCreateBody(), admin).andExpect(status().isCreated());

    assertThat(hashedInTransaction).containsExactly(false);
  }

  @Test
  @DisplayName("[MEM-07] 관리자가 이미 있는 이메일로 등록하면 409 DUPLICATE이고 비밀번호 해시를 만들지 않는다")
  void duplicateAdminCreateDoesNotHash() throws Exception {
    MockHttpSession admin = loginAsAdmin();
    recordTransactionWhileHashing();

    send(post("/api/admin/members"), adminCreateBody(), admin)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"));

    assertThat(hashedInTransaction).isEmpty();
  }

  @Test
  @DisplayName("[MEM-07] 관리자가 등록할 비밀번호의 해시를 만드는 사이 같은 이메일이 먼저 쓰이면 409 DUPLICATE이고 그 이메일의 회원은 한 명이다")
  void adminCreateAfterDuplicate() throws Exception {
    MockHttpSession admin = loginAsAdmin();
    jdbc.update("UPDATE member SET email = 'before-hashing@farm.com' WHERE id = ?", memberId);
    doAnswer(
            invocation -> {
              jdbc.update("UPDATE member SET email = ? WHERE id = ?", EMAIL, memberId);
              return invocation.callRealMethod();
            })
        .when(passwordEncoder)
        .encode(any());

    send(post("/api/admin/members"), adminCreateBody(), admin)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"));

    assertThat(jdbc.queryForList("SELECT id FROM member WHERE email = ?", Long.class, EMAIL))
        .containsExactly(memberId);
  }

  @Test
  @DisplayName("[MEM-11] 임시 비밀번호 발급은 비밀번호 해시를 트랜잭션 밖에서 만든다")
  void temporaryPasswordHashesOutsideTransaction() throws Exception {
    MockHttpSession admin = loginAsAdmin();
    recordTransactionWhileHashing();

    send(
            post("/api/admin/members/" + memberId + "/reset-password"),
            "{\"reason\":\"전화로 요청함\"}",
            admin)
        .andExpect(status().isOk());

    assertThat(hashedInTransaction).containsExactly(false);
  }

  @Test
  @DisplayName("[MEM-11] 임시 비밀번호의 해시를 만드는 사이 회원이 탈퇴하면 409 INVALID_STATE이고 비밀번호는 그대로다")
  void temporaryPasswordAfterWithdrawal() throws Exception {
    MockHttpSession admin = loginAsAdmin();
    Object before = member().get("password");
    doAnswer(
            invocation -> {
              jdbc.update(
                  "UPDATE member SET status = 'WITHDRAWN', withdrawn_at = NOW() WHERE id = ?",
                  memberId);
              return invocation.callRealMethod();
            })
        .when(passwordEncoder)
        .encode(any());

    send(
            post("/api/admin/members/" + memberId + "/reset-password"),
            "{\"reason\":\"전화로 요청함\"}",
            admin)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(member()).containsEntry("password", before);
  }

  private static ResultActions expectPasswordChanged(ResultActions result) throws Exception {
    result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFLICT_RETRY"));
    DeadlockWatch.clear();
    return result;
  }

  private void failUntilOneAttemptLeft() {
    for (int i = 1; i < PasswordAttempts.MAX_FAILURES; i++) {
      attemptLimiter.record(Kind.CURRENT_PASSWORD, String.valueOf(memberId), IP, false);
    }
  }

  private boolean currentPasswordLocked() {
    return attemptLimiter.isLocked(Kind.CURRENT_PASSWORD, String.valueOf(memberId), IP);
  }

  private void changePasswordWhileMatching(String rawPassword) {
    doAnswer(
            invocation -> {
              Object matches = invocation.callRealMethod();
              jdbc.update("UPDATE member SET password = ? WHERE id = ?", otherHash, memberId);
              return matches;
            })
        .when(passwordEncoder)
        .matches(eq(rawPassword), anyString());
  }

  private void recordTransactionWhileHashing() {
    doAnswer(
            invocation -> {
              hashedInTransaction.add(
                  TransactionSynchronizationManager.isActualTransactionActive());
              return invocation.callRealMethod();
            })
        .when(passwordEncoder)
        .matches(any(), any());
    doAnswer(
            invocation -> {
              hashedInTransaction.add(
                  TransactionSynchronizationManager.isActualTransactionActive());
              return invocation.callRealMethod();
            })
        .when(passwordEncoder)
        .encode(any());
  }

  private MockHttpSession loginAsAdmin() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    return login(ADMIN_EMAIL);
  }

  private MockHttpSession login() throws Exception {
    return login(EMAIL);
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        send(post(LOGIN), loginBody(email, PASSWORD), new MockHttpSession())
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

  private static String signupBody() {
    return """
    {"email":"%s","password":"farm1234","name":"김농부","phone":"010-1234-5678",
     "agreeTerms":true,"agreePrivacy":true}
    """
        .formatted(EMAIL);
  }

  private static String adminCreateBody() {
    return """
    {"email":"%s","password":"farm1234","name":"김농부","phone":"010-1234-5678",
     "memberType":"USER","reason":"오프라인 신청"}
    """
        .formatted(EMAIL);
  }

  private static String loginBody(String password) {
    return loginBody(EMAIL, password);
  }

  private static String loginBody(String email, String password) {
    return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
  }

  private Map<String, Object> member() {
    return jdbc.queryForMap("SELECT password, status, email FROM member WHERE id = ?", memberId);
  }
}
