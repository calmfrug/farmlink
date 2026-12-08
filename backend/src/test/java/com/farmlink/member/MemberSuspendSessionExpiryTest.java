package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class MemberSuspendSessionExpiryTest extends SpyBeansIntegrationTestBase {

  private static final String ADMIN_EMAIL = "admin@farm.com";
  private static final String USER_EMAIL = "user@farm.com";
  private static final String OTHER_EMAIL = "other@farm.com";
  private static final String REASON = "허위 정보로 가입한 사실이 확인됨";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired SessionRegistry sessionRegistry;
  @Autowired MemberAdminService adminService;
  @Autowired PlatformTransactionManager transactionManager;

  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
  private long adminId;
  private long userId;
  private MockHttpSession admin;
  private MockHttpSession userFirst;
  private MockHttpSession userSecond;

  @BeforeEach
  void setUp() throws Exception {
    cleanRows();
    adminId = MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    userId = MemberFixture.insert(jdbc, passwordEncoder, USER_EMAIL, "USER", "ACTIVE");
    admin = login(ADMIN_EMAIL);
    userFirst = login(USER_EMAIL);
    userSecond = login(USER_EMAIL);
    logs.start();
    ((Logger) LoggerFactory.getLogger("com.farmlink.member")).addAppender(logs);
  }

  @AfterEach
  void cleanUp() {
    ((Logger) LoggerFactory.getLogger("com.farmlink.member")).detachAppender(logs);
    cleanRows();
  }

  private void cleanRows() {
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN"
            + " (SELECT id FROM member WHERE email IN (?, ?))",
        ADMIN_EMAIL,
        USER_EMAIL);
    jdbc.update("DELETE FROM member WHERE email IN (?, ?)", ADMIN_EMAIL, USER_EMAIL);
  }

  @Test
  @DisplayName("[MEM-06] 정지가 커밋되면 SessionRegistry의 그 회원 세션이 모두 만료 표시이고 다른 회원은 그대로다")
  void expiresAllSessionsAfterCommit() throws Exception {
    assertThat(expiredOf(userFirst)).isFalse();
    assertThat(expiredOf(userSecond)).isFalse();

    suspendOverHttp().andExpect(status().isOk());

    assertThat(expiredOf(userFirst)).isTrue();
    assertThat(expiredOf(userSecond)).isTrue();
    assertThat(expiredOf(admin)).isFalse();
  }

  @Test
  @DisplayName("[MEM-06] 이벤트 발행 뒤 롤백되는 정지는 세션이 만료되지 않고 status가 ACTIVE다")
  void rollbackKeepsSessions() {
    assertThatThrownBy(() ->
            new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> {
                  adminService.suspend(userId, new ReasonRequest(REASON), adminId);
                  throw new IllegalStateException("rollback");
                }))
        .isInstanceOf(IllegalStateException.class);

    assertThat(expiredOf(userFirst)).isFalse();
    assertThat(expiredOf(userSecond)).isFalse();
    assertThat(jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, userId))
        .isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("[MEM-06] 세션 만료 리스너가 예외를 던져도 정지 응답은 200이고 ERROR 로그가 남는다")
  void listenerFailureKeepsResponse() throws Exception {
    IllegalStateException failure = new IllegalStateException("registry down");
    doThrow(failure).when(expirer).expireAllSessions(any());

    suspendOverHttp().andExpect(status().isOk());

    assertThat(jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, userId))
        .isEqualTo("SUSPENDED");
    assertThat(logs.list)
        .anyMatch(event ->
            event.getLevel() == Level.ERROR
                && event.getLoggerName().endsWith(".MemberSessionExpiryListener")
                && event.getFormattedMessage().contains("memberId=" + userId)
                && event.getThrowableProxy() != null
                && event.getThrowableProxy().getMessage().equals(failure.getMessage()));
  }

  @Test
  @DisplayName("[MEM-06] 정지로 만료 표시된 세션 쿠키로 로그인하면 403 ACCOUNT_SUSPENDED이고 해제 뒤에는 200이다")
  void loginWithExpiredSessionCookie() throws Exception {
    suspendOverHttp().andExpect(status().isOk());

    loginRequest(USER_EMAIL, userFirst)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));

    mockMvc
        .perform(
            withToken(post("/api/admin/members/" + userId + "/resume"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + REASON + "\"}"))
        .andExpect(status().isOk());

    loginRequest(USER_EMAIL, userFirst).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-06] 정지로 만료 표시된 세션 쿠키로 다른 ACTIVE 회원이 로그인하면 200이다")
  void otherMemberLoginWithExpiredSessionCookie() throws Exception {
    long otherId = MemberFixture.insert(jdbc, passwordEncoder, OTHER_EMAIL, "USER", "ACTIVE");
    try {
      suspendOverHttp().andExpect(status().isOk());

      loginRequest(OTHER_EMAIL, userFirst).andExpect(status().isOk());
    } finally {
      jdbc.update("DELETE FROM member WHERE id = ?", otherId);
    }
  }

  @Test
  @DisplayName("[MEM-06] 정지로 만료 표시된 세션 쿠키로 로그인이 아닌 보호 경로를 부르면 401 UNAUTHORIZED다")
  void protectedPathWithExpiredSessionCookie() throws Exception {
    suspendOverHttp().andExpect(status().isOk());

    mockMvc
        .perform(get("/api/members/me").session(userFirst))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  private org.springframework.test.web.servlet.ResultActions loginRequest(
      String email, MockHttpSession session) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/auth/login"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)));
  }

  private org.springframework.test.web.servlet.ResultActions suspendOverHttp() throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members/" + userId + "/suspend"))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"" + REASON + "\"}"));
  }

  private boolean expiredOf(MockHttpSession session) {
    SessionInformation info = sessionRegistry.getSessionInformation(session.getId());
    return info.isExpired();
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
