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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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
import org.springframework.web.util.WebUtils;

class CredentialVersionApiTest extends SpyBeansIntegrationTestBase {

  private static final String EMAIL = "credential@farm.com";
  private static final String ADMIN_EMAIL = "credential-admin@farm.com";
  private static final String ME = "/api/members/me";
  private static final String NEW_PASSWORD = "newfarm5678";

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

    changePassword(current).andExpect(status().isNoContent());

    expectUnauthorized(other);
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호를 바꾼 뒤 새 비밀번호로 로그인한 세션은 내 정보를 조회할 수 있다")
  void loginAfterChange() throws Exception {
    changePassword(login(EMAIL, null)).andExpect(status().isNoContent());

    MockHttpSession session = login(EMAIL, null, NEW_PASSWORD);

    mockMvc.perform(get(ME).session(session)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호를 바꾼 요청의 세션은 id와 CSRF 토큰이 그대로다")
  void changeKeepsSessionIdAndToken() throws Exception {
    MockHttpSession current = login(EMAIL, null);
    String before = current.getId();

    changePassword(current)
        .andExpect(status().isNoContent())
        .andExpect(cookie().doesNotExist("XSRF-TOKEN"));

    assertThat(current.getId()).isEqualTo(before);
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호 변경이 끝나기 전에 같은 세션이 로그아웃하면 변경 응답은 새 세션을 만들지 않는다")
  void changeAfterLogout() throws Exception {
    MockHttpSession current = login(EMAIL, null);
    doAnswer(
            invocation -> {
              Object result = invocation.callRealMethod();
              executor.submit(() -> send(post("/api/auth/logout"), "", current).andReturn()).get();
              return result;
            })
        .when(passwordEncoder)
        .encode(NEW_PASSWORD);

    MockHttpSession after =
        (MockHttpSession)
            changePassword(current)
                .andExpect(status().isNoContent())
                .andReturn()
                .getRequest()
                .getSession(false);

    assertThat(after).isNull();
  }

  @Test
  @DisplayName("[MEM-03] 비밀번호 변경이 커밋되고 세션을 고치기 전에 같은 세션의 다른 요청이 와도 그 요청은 200이고 두 요청의 세션이 유지된다")
  void otherRequestWhileRefreshing() throws Exception {
    MockHttpSession current = login(EMAIL, null);
    AtomicReference<Thread> otherThread = new AtomicReference<>();
    List<Future<Integer>> other = new ArrayList<>();
    doAnswer(
            invocation -> {
              Future<Integer> pending =
                  executor.submit(() -> {
                    otherThread.set(Thread.currentThread());
                    return mockMvc
                        .perform(get(ME).session(current))
                        .andReturn()
                        .getResponse()
                        .getStatus();
                  });
              other.add(pending);
              awaitSessionLockOrDone(otherThread, pending, current);
              return invocation.callRealMethod();
            })
        .when(loginSessionHandler)
        .refresh(any(), any());

    changePassword(current).andExpect(status().isNoContent());

    assertThat(other.getFirst().get(10, TimeUnit.SECONDS)).isEqualTo(200);
    mockMvc.perform(get(ME).session(current)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-11] 비밀번호를 바꾸거나 임시 비밀번호를 발급하면 credential_version이 1씩 오른다")
  void versionIncrements() throws Exception {
    MockHttpSession current = login(EMAIL, null);
    changePassword(current).andExpect(status().isNoContent());

    resetPassword(login(ADMIN_EMAIL, "ADMIN")).andExpect(status().isOk());

    assertThat(
            jdbc.queryForObject(
                "SELECT credential_version FROM member WHERE id = ?", Integer.class, memberId))
        .isEqualTo(2);
  }

  private static void awaitSessionLockOrDone(
      AtomicReference<Thread> thread, Future<?> pending, MockHttpSession session) {
    int sessionLock = System.identityHashCode(WebUtils.getSessionMutex(session));
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (!pending.isDone() && !waitsFor(thread.get(), sessionLock)) {
      assertThat(System.nanoTime()).isLessThan(deadline);
      Thread.onSpinWait();
    }
  }

  private static boolean waitsFor(Thread thread, int lock) {
    if (thread == null) {
      return false;
    }
    ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(thread.threadId());
    return info != null
        && info.getThreadState() == Thread.State.BLOCKED
        && info.getLockInfo() != null
        && info.getLockInfo().getIdentityHashCode() == lock;
  }

  private void expectUnauthorized(MockHttpSession session) throws Exception {
    mockMvc
        .perform(get(ME).session(session))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  private ResultActions changePassword(MockHttpSession session) throws Exception {
    return send(
        patch(ME + "/password"),
        "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(PASSWORD, NEW_PASSWORD),
        session);
  }

  private ResultActions resetPassword(MockHttpSession admin) throws Exception {
    return send(
        post("/api/admin/members/" + memberId + "/reset-password"),
        "{\"reason\":\"전화로 요청함\"}",
        admin);
  }

  private MockHttpSession login(String email, String insertAs) throws Exception {
    return login(email, insertAs, PASSWORD);
  }

  private MockHttpSession login(String email, String insertAs, String password) throws Exception {
    if (insertAs != null) {
      MemberFixture.insert(jdbc, passwordEncoder, email, insertAs, "ACTIVE");
    }
    return (MockHttpSession)
        send(
                post("/api/auth/login"),
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password),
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
