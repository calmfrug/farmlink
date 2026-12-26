package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.mockito.Mockito;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class SeekerPostConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final String EMAIL = "sprace-seeker@farm.com";
  private static final long GATE_SECONDS = 10;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @AfterEach
  void cleanUp() {
    Mockito.reset(seekerPostMapper, memberMapper);
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update(
        "DELETE FROM member WHERE email = ? OR email LIKE 'withdrawn\\_%@deleted.local'", EMAIL);
  }

  @RepeatedTest(5)
  @DisplayName(
      "[SEK-01] OPEN 구직 글이 없는 회원이 등록 두 건을 동시에 보내면 하나는 201, 하나는 409 DUPLICATE이고 OPEN 글은 1건이다")
  void concurrentCreatesLeaveOneOpenPost() throws Exception {
    long memberId = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    MockHttpSession session = login();
    CyclicBarrier bothChecked = new CyclicBarrier(2);
    doAnswer(
            invocation -> {
              bothChecked.await(GATE_SECONDS, TimeUnit.SECONDS);
              return realCall(invocation);
            })
        .when(seekerPostMapper)
        .insert(any());

    List<String> results;
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> first = executor.submit(() -> perform(createRequest(session)));
      Future<String> second = executor.submit(() -> perform(createRequest(session)));
      results = List.of(first.get(), second.get());
    }

    assertThat(results).containsExactlyInAnyOrder("201", "409 DUPLICATE");
    assertThat(openCount(memberId)).isEqualTo(1);
  }

  @RepeatedTest(5)
  @DisplayName(
      "[SEK-01] 등록과 작성자 탈퇴를 동시에 보내면 교착이 없고 탈퇴는 204이고 등록은 201이거나(탈퇴가 그 글을 CLOSED로 마감) 탈퇴가 먼저면 409 INVALID_STATE다")
  void createVersusWithdraw() throws Exception {
    long memberId = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    MockHttpSession createSession = login();
    MockHttpSession withdrawSession = login();
    AtomicReference<Thread> withdrawThread = new AtomicReference<>();
    CountDownLatch createPassedFilter = new CountDownLatch(1);
    doAnswer(
            invocation -> {
              Object result = realCall(invocation);
              if (Thread.currentThread() != withdrawThread.get()) {
                createPassedFilter.countDown();
              }
              return result;
            })
        .when(memberMapper)
        .existsActiveWithCredentialVersion(any(), anyInt());
    doAnswer(
            invocation -> {
              createPassedFilter.await(GATE_SECONDS, TimeUnit.SECONDS);
              return realCall(invocation);
            })
        .when(memberMapper)
        .withdraw(any(), any(), any(), any());

    String create;
    String withdraw;
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> withdrawing =
          executor.submit(() -> {
            withdrawThread.set(Thread.currentThread());
            start.await();
            return perform(
                withToken(delete("/api/members/me"))
                    .session(withdrawSession)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"password\":\"%s\"}".formatted(PASSWORD)));
          });
      Future<String> creating =
          executor.submit(() -> {
            start.await();
            return perform(createRequest(createSession));
          });
      start.countDown();
      withdraw = withdrawing.get();
      create = creating.get();
    }

    assertThat(withdraw).isEqualTo("204");
    assertThat(memberStatus(memberId)).isEqualTo("WITHDRAWN");
    assertThat(create).isIn("201", "409 INVALID_STATE");
    assertThat(openCount(memberId)).isZero();
    assertThat(closedCount(memberId)).isEqualTo(create.equals("201") ? 1 : 0);
  }

  private MockHttpServletRequestBuilder createRequest(MockHttpSession session) {
    return withToken(post("/api/seeker-posts"))
        .session(session)
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"title":"주말 사과 수확 가능해요","regionCode":"47","desiredWage":120000,
             "desiredWageType":"DAILY",
             "availableDates":["%s"]}
            """
                .formatted(LocalDate.now(clock).plusDays(2)));
  }

  private String perform(MockHttpServletRequestBuilder request) throws Exception {
    var response = mockMvc.perform(request).andReturn().getResponse();
    int status = response.getStatus();
    if (status < 300) {
      return String.valueOf(status);
    }
    String body = response.getContentAsString();
    for (String code : List.of("DUPLICATE", "INVALID_STATE")) {
      if (body.contains("\"" + code + "\"")) {
        return status + " " + code;
      }
    }
    return status + " " + body;
  }

  private int closedCount(long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM seeker_post WHERE member_id = ? AND status = 'CLOSED'",
        Integer.class,
        memberId);
  }

  private int openCount(long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM seeker_post WHERE member_id = ? AND status = 'OPEN'",
        Integer.class,
        memberId);
  }

  private String memberStatus(long id) {
    return jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, id);
  }

  private static Object realCall(InvocationOnMock invocation) throws Throwable {
    return Mockito.mockingDetails(invocation.getMock())
        .getMockCreationSettings()
        .getDefaultAnswer()
        .answer(invocation);
  }

  private MockHttpSession login() throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
