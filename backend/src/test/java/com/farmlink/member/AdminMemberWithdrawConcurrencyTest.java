package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class AdminMemberWithdrawConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int EACH = 50;
  private static final String ADMIN_EMAIL = "wdadmin-admin@farm.com";
  private static final String USER_EMAIL = "wdadmin-user@farm.com";
  private static final long LOCK_HOLD_MILLIS = 500;
  private static final long START_SECONDS = 10;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private final CountDownLatch updateReadMember = new CountDownLatch(1);
  private final CountDownLatch withdrawCommitted = new CountDownLatch(1);
  private final AtomicBoolean gateUsed = new AtomicBoolean();

  @BeforeEach
  void signalWithdrawCommit() {
    doAnswer(
            invocation -> {
              Object result = realCall(invocation);
              withdrawCommitted.countDown();
              return result;
            })
        .when(expirer)
        .expireAllSessions(any());
  }

  @AfterEach
  void cleanUp() {
    Mockito.reset(expirer, memberMapper);
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN (SELECT id FROM member"
            + " WHERE email LIKE 'wdadmin-%@farm.com' OR email LIKE 'withdrawn\\_%@deleted.local')");
    jdbc.update(
        "DELETE FROM member WHERE email LIKE 'wdadmin-%@farm.com'"
            + " OR email LIKE 'withdrawn\\_%@deleted.local'");
  }

  @Test
  @DisplayName(
      "[MEM-06] 같은 USER에 관리자 탈퇴 처리 50건과 본인 정보 수정 50건을 동시에 보내면 탈퇴 처리 성공 1, 나머지 탈퇴 처리는 409 INVALID_STATE이고 최종 name이 탈퇴회원이다")
  void adminWithdrawVersusSelfUpdate() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    long userId = MemberFixture.insert(jdbc, passwordEncoder, USER_EMAIL, "USER", "ACTIVE");
    MockHttpSession adminTemplate = login(ADMIN_EMAIL);
    MockHttpSession userTemplate = login(USER_EMAIL);
    doAnswer(
            invocation -> {
              Object result = realCall(invocation);
              updateReadMember.countDown();
              return result;
            })
        .when(memberMapper)
        .findByIdForUpdate(any());
    doAnswer(this::firstCallWaitsForWithdrawCommit)
        .when(memberMapper)
        .updateProfile(any(), any(), any(), any(), any());
    List<MockHttpServletRequestBuilder> withdraws = new ArrayList<>();
    List<MockHttpServletRequestBuilder> updates = new ArrayList<>();
    for (int i = 0; i < EACH; i++) {
      withdraws.add(
          withToken(post("/api/admin/members/{id}/withdraw", userId))
              .session(copyOf(adminTemplate))
              .contentType(MediaType.APPLICATION_JSON)
              .content("{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}"));
      updates.add(
          withToken(patch("/api/members/me"))
              .session(copyOf(userTemplate))
              .contentType(MediaType.APPLICATION_JSON)
              .content("{\"name\":\"박농부\"}"));
    }

    List<String> withdrawResults = new ArrayList<>();
    List<String> updateResults = new ArrayList<>();
    race(withdraws, updates, withdrawResults, updateResults);

    assertThat(withdrawResults).hasSize(EACH);
    assertThat(withdrawResults.stream().filter(r -> r.equals("200")).count()).isEqualTo(1);
    assertThat(withdrawResults.stream().filter(r -> r.equals("409 INVALID_STATE")).count())
        .isEqualTo(EACH - 1);
    assertThat(updateResults).hasSize(EACH);
    assertThat(updateResults)
        .allMatch(r -> r.equals("200") || r.equals("409 INVALID_STATE") || r.equals("401"));
    assertThat(jdbc.queryForObject("SELECT name FROM member WHERE id = ?", String.class, userId))
        .isEqualTo("탈퇴회원");
    assertThat(jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, userId))
        .isEqualTo("WITHDRAWN");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_history WHERE member_id = ? AND action = 'WITHDRAW'",
                Integer.class,
                userId))
        .isEqualTo(1);
  }

  private void race(
      List<MockHttpServletRequestBuilder> withdraws,
      List<MockHttpServletRequestBuilder> updates,
      List<String> withdrawResults,
      List<String> updateResults)
      throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> withdrawFutures = new ArrayList<>();
    List<Future<String>> updateFutures = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(EACH * 2)) {
      for (int i = 0; i < EACH; i++) {
        MockHttpServletRequestBuilder withdraw = withdraws.get(i);
        MockHttpServletRequestBuilder update = updates.get(i);
        withdrawFutures.add(executor.submit(() -> perform(withdraw, updateReadMember)));
        updateFutures.add(executor.submit(() -> perform(update, start)));
      }
      start.countDown();
      for (var f : withdrawFutures) withdrawResults.add(f.get());
      for (var f : updateFutures) updateResults.add(f.get());
    }
  }

  private String perform(MockHttpServletRequestBuilder request, CountDownLatch start)
      throws Exception {
    assertThat(start.await(START_SECONDS, TimeUnit.SECONDS)).isTrue();
    var response = mockMvc.perform(request).andReturn().getResponse();
    int status = response.getStatus();
    if (status < 300 || status == 401) {
      return String.valueOf(status);
    }
    String body = response.getContentAsString();
    for (String code : List.of("WITHDRAW_BLOCKED", "INVALID_STATE")) {
      if (body.contains("\"" + code + "\"")) {
        return status + " " + code;
      }
    }
    return status + " " + body;
  }

  private Object firstCallWaitsForWithdrawCommit(InvocationOnMock invocation) throws Throwable {
    if (gateUsed.compareAndSet(false, true)) {
      withdrawCommitted.await(LOCK_HOLD_MILLIS, TimeUnit.MILLISECONDS);
    }
    return realCall(invocation);
  }

  private static Object realCall(InvocationOnMock invocation) throws Throwable {
    return Mockito.mockingDetails(invocation.getMock())
        .getMockCreationSettings()
        .getDefaultAnswer()
        .answer(invocation);
  }

  private static MockHttpSession copyOf(MockHttpSession template) {
    MockHttpSession session = new MockHttpSession();
    String key = HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
    session.setAttribute(key, template.getAttribute(key));
    return session;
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
