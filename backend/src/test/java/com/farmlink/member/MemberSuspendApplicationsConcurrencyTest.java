package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

class MemberSuspendApplicationsConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int OTHERS = 99;
  private static final String ADMIN_EMAIL = "susprace-admin@farm.com";
  private static final String PARTY_EMAIL = "susprace-party@farm.com";
  private static final String COUNTERPART_EMAIL = "susprace-counterpart@farm.com";
  private static final String REASON_BODY = "{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private static final long GATE_SECONDS = 5;
  private static final int CROSS_ROUNDS = 20;
  private volatile boolean commitHeld;
  private final AtomicReference<Thread> suspender = new AtomicReference<>();
  private final CountDownLatch suspendUpdatedApplications = new CountDownLatch(1);
  private final CountDownLatch acceptReachedMemberLock = new CountDownLatch(1);

  private enum Order {
    SIMULTANEOUS,
    SUSPEND_FIRST,
    OTHERS_FIRST
  }

  @AfterEach
  void cleanUp() {
    Mockito.reset(memberMapper);
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'susprace-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'susprace-%@farm.com'");
  }

  @ParameterizedTest
  @EnumSource(Order.class)
  @DisplayName(
      "[MEM-06] 구인자 P의 정지 1건과 서로 다른 작업자 지원 99건을 동시에(또는 한쪽을 먼저 끝내고) 보내면 그 공고에 APPLIED 지원이 남지 않고 정지 뒤 지원은 404 NOT_FOUND다")
  void suspendVersusApplyToPostersJob(Order order) throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    long posterId = MemberFixture.insert(jdbc, passwordEncoder, PARTY_EMAIL, "USER", "ACTIVE");
    long jobId = openJob(posterId);
    MockHttpSession admin = login(ADMIN_EMAIL);
    List<MockHttpSession> workers = new ArrayList<>();
    for (int i = 0; i < OTHERS; i++) {
      String email = "susprace-w" + i + "@farm.com";
      MemberFixture.insert(jdbc, passwordEncoder, email, "USER", "ACTIVE");
      workers.add(login(email));
    }
    List<String> results =
        run(
            order,
            start -> suspendCall(posterId, admin, start),
            start -> {
              List<Callable<String>> applies = new ArrayList<>();
              String applyBody = ApplicationFixture.applyBody(jdbc, jobId);
              for (MockHttpSession worker : workers) {
                applies.add(
                    call(
                        () ->
                            withToken(post("/api/jobs/{id}/applications", jobId))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(applyBody)
                                .session(worker),
                        start));
              }
              return applies;
            });

    assertThat(results.get(0)).isEqualTo("200");
    List<String> applies = results.subList(1, results.size());
    assertThat(applies).allMatch(r -> r.equals("201") || r.equals("404 NOT_FOUND"));
    if (order == Order.SUSPEND_FIRST) {
      assertThat(applies).allMatch(r -> r.equals("404 NOT_FOUND"));
    } else if (order == Order.OTHERS_FIRST) {
      assertThat(applies).allMatch(r -> r.equals("201"));
    }
    assertThat(count("job_post_id = ? AND status = 'APPLIED'", jobId)).isZero();
    assertThat(count("job_post_id = ? AND canceled_by = 'SYSTEM'", jobId))
        .isEqualTo(results.stream().filter(r -> r.equals("201")).count());
    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/applications", jobId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(ApplicationFixture.applyBody(jdbc, jobId))
                .session(workers.get(0)))
        .andExpect(status().isNotFound());
  }

  @ParameterizedTest
  @EnumSource(Order.class)
  @DisplayName(
      "[MEM-06] 작업자 W가 낸 APPLIED 지원에 W의 정지 1건과 구인자의 수락 99건을 동시에(또는 한쪽을 먼저 끝내고) 보내면 정지가 먼저면 CANCELED(SYSTEM)이고 수락은 모두 INVALID_STATE, 수락이 먼저면 ACCEPTED 유지이며 APPLIED로 남지 않는다")
  void suspendWorkerVersusAccept(Order order) throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, passwordEncoder, PARTY_EMAIL, "USER", "ACTIVE");
    long posterId =
        MemberFixture.insert(jdbc, passwordEncoder, COUNTERPART_EMAIL, "USER", "ACTIVE");
    long applicationId = ApplicationFixture.insert(jdbc, openJob(posterId), workerId, "APPLIED");

    List<String> accepts = suspendVersusAccepts(order, workerId, COUNTERPART_EMAIL, applicationId);

    assertAcceptOutcome(order, applicationId, accepts, false);
  }

  @ParameterizedTest
  @EnumSource(Order.class)
  @DisplayName(
      "[MEM-06] 구인자 P의 공고에 온 APPLIED 지원에 P의 정지 1건과 P의 수락 99건을 동시에(또는 한쪽을 먼저 끝내고) 보내면 정지가 먼저면 CANCELED(SYSTEM)이고 수락은 모두 INVALID_STATE 또는 401(정지 커밋 뒤 요청), 수락이 먼저면 ACCEPTED 유지다")
  void suspendPosterVersusAccept(Order order) throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    long posterId = MemberFixture.insert(jdbc, passwordEncoder, PARTY_EMAIL, "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, passwordEncoder, COUNTERPART_EMAIL, "USER", "ACTIVE");
    long applicationId = ApplicationFixture.insert(jdbc, openJob(posterId), workerId, "APPLIED");

    List<String> accepts = suspendVersusAccepts(order, posterId, PARTY_EMAIL, applicationId);

    assertAcceptOutcome(order, applicationId, accepts, true);
  }

  @Test
  @DisplayName(
      "[MEM-06] 작업자 W의 정지가 지원을 취소한 뒤 커밋하기 전에 구인자의 수락이 들어오면 수락은 INVALID_STATE이고 지원은 CANCELED(SYSTEM)으로 남는다")
  void suspendWorkerCommitHeldWhileAcceptArrives() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, passwordEncoder, PARTY_EMAIL, "USER", "ACTIVE");
    long posterId =
        MemberFixture.insert(jdbc, passwordEncoder, COUNTERPART_EMAIL, "USER", "ACTIVE");
    long applicationId = ApplicationFixture.insert(jdbc, openJob(posterId), workerId, "APPLIED");
    holdSuspendCommitUntilAcceptArrives();

    List<String> accepts =
        suspendVersusAccepts(Order.SIMULTANEOUS, workerId, COUNTERPART_EMAIL, applicationId);

    assertThat(accepts).allMatch(r -> r.equals("409 INVALID_STATE"));
    assertAcceptOutcome(Order.SIMULTANEOUS, applicationId, accepts, false);
  }

  @Test
  @DisplayName(
      "[MEM-06] 구인자 P의 정지가 지원을 취소한 뒤 커밋하기 전에 P의 수락이 들어오면 수락은 INVALID_STATE 또는 401이고 지원은 CANCELED(SYSTEM)으로 남는다")
  void suspendPosterCommitHeldWhileAcceptArrives() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    long posterId = MemberFixture.insert(jdbc, passwordEncoder, PARTY_EMAIL, "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, passwordEncoder, COUNTERPART_EMAIL, "USER", "ACTIVE");
    long applicationId = ApplicationFixture.insert(jdbc, openJob(posterId), workerId, "APPLIED");
    holdSuspendCommitUntilAcceptArrives();

    List<String> accepts =
        suspendVersusAccepts(Order.SIMULTANEOUS, posterId, PARTY_EMAIL, applicationId);

    assertThat(accepts).allMatch(r -> r.equals("409 INVALID_STATE") || r.equals("401"));
    assertAcceptOutcome(Order.SIMULTANEOUS, applicationId, accepts, true);
  }

  @Test
  @DisplayName(
      "[MEM-06] 서로의 공고에 서로가 낸 APPLIED 지원이 있는 두 회원의 정지를 동시에 보내면 두 정지 모두 200이고 두 지원이 모두 CANCELED(SYSTEM)이다")
  void suspendTwoMembersWithCrossApplications() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    MockHttpSession admin = login(ADMIN_EMAIL);
    for (int round = 0; round < CROSS_ROUNDS; round++) {
      long a =
          MemberFixture.insert(
              jdbc, passwordEncoder, "susprace-a" + round + "@farm.com", "USER", "ACTIVE");
      long b =
          MemberFixture.insert(
              jdbc, passwordEncoder, "susprace-b" + round + "@farm.com", "USER", "ACTIVE");
      long jobOfA = openJob(a);
      long jobOfB = openJob(b);
      long appliedByB = ApplicationFixture.insert(jdbc, jobOfA, b, "APPLIED");
      long appliedByA = ApplicationFixture.insert(jdbc, jobOfB, a, "APPLIED");
      CountDownLatch start = new CountDownLatch(1);

      List<String> results =
          race(
              List.of(suspendCall(a, copyOf(admin), start), suspendCall(b, copyOf(admin), start)),
              start);

      assertThat(results).containsExactly("200", "200");
      assertThat(
              jdbc.queryForList(
                  "SELECT status, canceled_by FROM job_application WHERE id IN (?, ?)",
                  appliedByB,
                  appliedByA))
          .allSatisfy(row -> {
            assertThat(row.get("status")).isEqualTo("CANCELED");
            assertThat(row.get("canceled_by")).isEqualTo("SYSTEM");
          });
    }
  }

  private void holdSuspendCommitUntilAcceptArrives() {
    commitHeld = true;
    doAnswer(
            invocation -> {
              Object result = realCall(invocation);
              suspender.set(Thread.currentThread());
              suspendUpdatedApplications.countDown();
              return result;
            })
        .when(memberMapper)
        .updateStatus(any(), any(), any());
    doAnswer(
            invocation -> {
              if (Thread.currentThread() == suspender.get()) {
                awaitQuietly(acceptReachedMemberLock);
              }
              return realCall(invocation);
            })
        .when(memberMapper)
        .findById(any());
    doAnswer(
            invocation -> {
              if (suspender.get() != null && Thread.currentThread() != suspender.get()) {
                acceptReachedMemberLock.countDown();
              }
              return realCall(invocation);
            })
        .when(memberMapper)
        .lockRowForShare(any());
  }

  private static Object realCall(InvocationOnMock invocation) throws Throwable {
    return Mockito.mockingDetails(invocation.getMock())
        .getMockCreationSettings()
        .getDefaultAnswer()
        .answer(invocation);
  }

  @ParameterizedTest
  @EnumSource(Order.class)
  @DisplayName(
      "[MEM-06] 작업자 W의 정지 1건과 W 본인의 지원 99건(서로 다른 공고)을 동시에(또는 한쪽을 먼저 끝내고) 보내면 W의 APPLIED 지원이 남지 않는다")
  void suspendWorkerVersusOwnApplies(Order order) throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, passwordEncoder, PARTY_EMAIL, "USER", "ACTIVE");
    long posterId =
        MemberFixture.insert(jdbc, passwordEncoder, COUNTERPART_EMAIL, "USER", "ACTIVE");
    MockHttpSession admin = login(ADMIN_EMAIL);
    MockHttpSession worker = login(PARTY_EMAIL);
    List<Long> jobIds = new ArrayList<>();
    for (int i = 0; i < OTHERS; i++) {
      jobIds.add(openJob(posterId));
    }

    List<String> results =
        run(
            order,
            start -> suspendCall(workerId, admin, start),
            start -> {
              List<Callable<String>> applies = new ArrayList<>();
              for (long jobId : jobIds) {
                String applyBody = ApplicationFixture.applyBody(jdbc, jobId);
                applies.add(
                    call(
                        () ->
                            withToken(post("/api/jobs/{id}/applications", jobId))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(applyBody)
                                .session(copyOf(worker)),
                        start));
              }
              return applies;
            });

    assertThat(results.get(0)).isEqualTo("200");
    List<String> applies = results.subList(1, results.size());
    assertThat(applies)
        .allMatch(r ->
            r.equals("201")
                || r.equals("401")
                || r.equals("404 NOT_FOUND")
                || r.equals("409 INVALID_STATE"));
    if (order == Order.SUSPEND_FIRST) {
      assertThat(applies).allMatch(r -> r.equals("401"));
    } else if (order == Order.OTHERS_FIRST) {
      assertThat(applies).allMatch(r -> r.equals("201"));
    }
    assertThat(count("applicant_id = ? AND status = 'APPLIED'", workerId)).isZero();
    assertThat(count("applicant_id = ? AND canceled_by = 'SYSTEM'", workerId))
        .isEqualTo(results.stream().filter(r -> r.equals("201")).count());
  }

  private List<String> suspendVersusAccepts(
      Order order, long suspendedId, String accepterEmail, long applicationId) throws Exception {
    MockHttpSession admin = login(ADMIN_EMAIL);
    MockHttpSession accepter = login(accepterEmail);
    List<String> results =
        run(
            order,
            start -> suspendCall(suspendedId, admin, start),
            start -> {
              List<Callable<String>> accepts = new ArrayList<>();
              for (int i = 0; i < OTHERS; i++) {
                accepts.add(
                    call(
                        () -> {
                          if (commitHeld) {
                            awaitQuietly(suspendUpdatedApplications);
                          }
                          return withToken(post("/api/applications/{id}/accept", applicationId))
                              .session(copyOf(accepter));
                        },
                        start));
              }
              return accepts;
            });
    assertThat(results.get(0)).isEqualTo("200");
    return results.subList(1, results.size());
  }

  private void assertAcceptOutcome(
      Order order, long applicationId, List<String> accepts, boolean accepterSuspended) {
    String applicationStatus =
        jdbc.queryForObject(
            "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
    long accepted = accepts.stream().filter(r -> r.equals("200")).count();
    if (accepterSuspended) {
      assertThat(accepts)
          .allMatch(r -> r.equals("200") || r.equals("409 INVALID_STATE") || r.equals("401"));
    } else {
      assertThat(accepts).allMatch(r -> r.equals("200") || r.equals("409 INVALID_STATE"));
    }
    if (order == Order.SUSPEND_FIRST) {
      assertThat(applicationStatus).isEqualTo("CANCELED");
      assertThat(accepts).allMatch(r -> r.equals(accepterSuspended ? "401" : "409 INVALID_STATE"));
    } else if (order == Order.OTHERS_FIRST) {
      assertThat(applicationStatus).isEqualTo("ACCEPTED");
    }
    if (applicationStatus.equals("CANCELED")) {
      assertThat(accepted).isZero();
      assertThat(
              jdbc.queryForObject(
                  "SELECT canceled_by FROM job_application WHERE id = ?",
                  String.class,
                  applicationId))
          .isEqualTo("SYSTEM");
    } else {
      assertThat(applicationStatus).isEqualTo("ACCEPTED");
      assertThat(accepted).isEqualTo(1);
      assertThat(
              jdbc.queryForObject(
                  "SELECT canceled_by FROM job_application WHERE id = ?",
                  String.class,
                  applicationId))
          .isNull();
      assertThat(
              jdbc.queryForObject(
                  "SELECT canceled_at FROM job_application WHERE id = ?",
                  java.sql.Timestamp.class,
                  applicationId))
          .isNull();
    }
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      latch.await(GATE_SECONDS, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private long count(String where, long id) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_application WHERE " + where, Long.class, id);
  }

  private long openJob(long posterId) {
    return JobFixture.insert(
        jdbc,
        posterId,
        "OPEN",
        LocalDateTime.of(2031, 3, 1, 9, 0),
        List.of(LocalDate.now().plusDays(3)));
  }

  private Callable<String> suspendCall(long memberId, MockHttpSession admin, CountDownLatch start) {
    return call(
        () ->
            withToken(post("/api/admin/members/{id}/suspend", memberId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(REASON_BODY),
        start);
  }

  private static List<String> run(
      Order order,
      Function<CountDownLatch, Callable<String>> suspend,
      Function<CountDownLatch, List<Callable<String>>> others)
      throws Exception {
    if (order == Order.SIMULTANEOUS) {
      CountDownLatch start = new CountDownLatch(1);
      List<Callable<String>> calls = new ArrayList<>();
      calls.add(suspend.apply(start));
      calls.addAll(others.apply(start));
      return race(calls, start);
    }
    CountDownLatch suspendStart = new CountDownLatch(1);
    CountDownLatch othersStart = new CountDownLatch(1);
    List<Callable<String>> suspendCalls = List.of(suspend.apply(suspendStart));
    List<Callable<String>> otherCalls = others.apply(othersStart);
    List<String> suspendResult;
    List<String> otherResults;
    if (order == Order.SUSPEND_FIRST) {
      suspendResult = race(suspendCalls, suspendStart);
      otherResults = race(otherCalls, othersStart);
    } else {
      otherResults = race(otherCalls, othersStart);
      suspendResult = race(suspendCalls, suspendStart);
    }
    List<String> results = new ArrayList<>(suspendResult);
    results.addAll(otherResults);
    return results;
  }

  private Callable<String> call(
      java.util.function.Supplier<
              org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder>
          request,
      CountDownLatch start) {
    return () -> {
      start.await();
      var response = mockMvc.perform(request.get()).andReturn().getResponse();
      int code = response.getStatus();
      if (code < 300 || code == 401) {
        return String.valueOf(code);
      }
      String body = response.getContentAsString();
      for (String error : List.of("NOT_FOUND", "INVALID_STATE")) {
        if (body.contains("\"" + error + "\"")) {
          return code + " " + error;
        }
      }
      return code + " " + body;
    };
  }

  private static List<String> race(List<Callable<String>> calls, CountDownLatch start)
      throws Exception {
    List<Future<String>> futures = new ArrayList<>();
    List<String> results = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(calls.size())) {
      for (Callable<String> call : calls) {
        futures.add(executor.submit(call));
      }
      start.countDown();
      for (var f : futures) results.add(f.get());
    }
    return results;
  }

  private static MockHttpSession copyOf(MockHttpSession template) {
    MockHttpSession session = new MockHttpSession();
    String key =
        org.springframework.security.web.context.HttpSessionSecurityContextRepository
            .SPRING_SECURITY_CONTEXT_KEY;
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
