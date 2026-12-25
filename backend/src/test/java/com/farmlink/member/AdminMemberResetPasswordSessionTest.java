package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

class AdminMemberResetPasswordSessionTest extends SpyBeansIntegrationTestBase {

  private static final String ADMIN_EMAIL = "resetpw-admin@farm.com";
  private static final String USER_EMAIL = "resetpw-user@farm.com";
  private static final String REASON = "회원이 비밀번호를 잊었다고 전화로 요청함";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private final JsonMapper json = JsonMapper.builder().build();
  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
  private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
  private Level rootLevel;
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
    rootLevel = root.getLevel();
    logs.start();
    root.addAppender(logs);
  }

  @AfterEach
  void cleanUp() {
    root.detachAppender(logs);
    root.setLevel(rootLevel);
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
  @DisplayName("[MEM-11] 로그인한 세션이 있는 회원에게 발급하면 그 세션의 다음 요청은 401 UNAUTHORIZED다")
  void expiresTargetSessions() throws Exception {
    mockMvc.perform(get("/api/members/me").session(user)).andExpect(status().isOk());

    reset().andExpect(status().isOk());

    mockMvc
        .perform(get("/api/members/me").session(user))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    mockMvc
        .perform(sameOrigin(get("/api/admin/members/" + userId)).session(admin))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-11] 세션 만료 리스너가 예외를 던져도 발급 응답은 200이고 temporaryPassword가 오며 ERROR 로그가 남는다")
  void listenerFailureKeepsResponse() throws Exception {
    IllegalStateException failure = new IllegalStateException("registry down");
    doThrow(failure).when(expirer).expireAllSessions(any());

    reset().andExpect(status().isOk()).andExpect(jsonPath("$.temporaryPassword").isString());

    assertThat(logs.list)
        .anyMatch(event ->
            event.getLevel() == Level.ERROR
                && event.getLoggerName().endsWith(".MemberSessionExpiryListener")
                && event.getFormattedMessage().contains("memberId=" + userId)
                && event.getThrowableProxy() != null
                && event.getThrowableProxy().getMessage().equals(failure.getMessage()));
  }

  @Test
  @DisplayName("[MEM-11] TRACE까지 켠 채 발급 요청을 처리하는 동안의 로그 어디에도 임시 비밀번호 평문이 없다")
  void temporaryPasswordNeverLogged() throws Exception {
    root.setLevel(Level.TRACE);

    String response =
        reset().andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    root.setLevel(rootLevel);

    String temporary = json.readTree(response).get("temporaryPassword").asString();
    assertThat(logs.list).isNotEmpty();
    assertThat(logs.list)
        .extracting(AdminMemberResetPasswordSessionTest::render)
        .noneMatch(line -> line.contains(temporary));
  }

  private static String render(ILoggingEvent event) {
    StringBuilder line = new StringBuilder(event.getFormattedMessage());
    for (IThrowableProxy t = event.getThrowableProxy(); t != null; t = t.getCause()) {
      line.append(' ').append(t.getMessage());
    }
    return line.toString();
  }

  private ResultActions reset() throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members/" + userId + "/reset-password"))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"" + REASON + "\"}"));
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
