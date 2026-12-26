package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class MemberWithdrawConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int OTHERS = 99;
  private static final String WORKER_EMAIL = "wdrace-worker@farm.com";
  private static final String POSTER_EMAIL = "wdrace-poster@farm.com";
  private static final long GATE_SECONDS = 2;
  private static final long LOCK_HOLD_MILLIS = 500;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private final CountDownLatch withdrawCommitted = new CountDownLatch(1);
  private final AtomicBoolean gateUsed = new AtomicBoolean();
  private final CountDownLatch withdrawReachedWrite = new CountDownLatch(1);
  private final CountDownLatch rivalWrote = new CountDownLatch(1);
  private final AtomicReference<Thread> withdrawThread = new AtomicReference<>();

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
    Mockito.reset(expirer, jobMapper, memberMapper);
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member WHERE email LIKE 'wdrace-%@farm.com'"
            + " OR email LIKE 'withdrawn\\_%@deleted.local'");
  }

  @Test
  @DisplayName(
      "[MEM-05] 지원자 X의 탈퇴 1건과 같은 APPLIED 지원 수락 99건을 동시에 보내면 먼저 잠근 쪽 결과만 남고 WITHDRAWN 회원의 ACCEPTED 지원이 없다")
  void withdrawVersusAccept() throws Exception {
    long posterId = MemberFixture.insert(jdbc, passwordEncoder, POSTER_EMAIL, "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, passwordEncoder, WORKER_EMAIL, "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    MockHttpSession poster = login(POSTER_EMAIL);
    MockHttpSession worker = login(WORKER_EMAIL);
    gateWithdrawWriteUntilRivalWrites();
    doAnswer(invocation ->
            invocation.getArgument(0).equals(workerId)
                ? signalRivalWrote(invocation)
                : realCall(invocation))
        .when(memberMapper)
        .lockRowForShare(any());

    List<String> results =
        race(
            withdrawRequest(worker),
            () -> withToken(post("/api/applications/{id}/accept", applicationId)).session(poster));

    String withdraw = results.get(0);
    List<String> accepts = results.subList(1, results.size());
    String applicationStatus =
        jdbc.queryForObject(
            "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
    if (withdraw.equals("204")) {
      assertThat(accepts).containsOnly("409 INVALID_STATE");
      assertThat(applicationStatus).isEqualTo("CANCELED");
      assertThat(
              jdbc.queryForObject(
                  "SELECT canceled_by FROM job_application WHERE id = ?",
                  String.class,
                  applicationId))
          .isEqualTo("SYSTEM");
      assertThat(memberStatus(workerId)).isEqualTo("WITHDRAWN");
    } else {
      assertThat(withdraw).isEqualTo("409 WITHDRAW_BLOCKED");
      assertThat(accepts.stream().filter(r -> r.equals("200")).count()).isEqualTo(1);
      assertThat(accepts.stream().filter(r -> r.equals("409 INVALID_STATE")).count())
          .isEqualTo(OTHERS - 1);
      assertThat(applicationStatus).isEqualTo("ACCEPTED");
      assertThat(memberStatus(workerId)).isEqualTo("ACTIVE");
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application a JOIN member m ON m.id = a.applicant_id"
                    + " WHERE m.status = 'WITHDRAWN' AND a.status = 'ACCEPTED'",
                Integer.class))
        .isZero();
  }

  @Test
  @DisplayName(
      "[MEM-05] 공고가 없는 회원이 공고 등록 99건과 탈퇴 1건을 동시에 보내면 탈퇴가 먼저면 등록은 409 INVALID_STATE 또는 401이고 공고 0건, 등록이 먼저면 탈퇴는 WITHDRAW_BLOCKED다")
  void jobCreateVersusWithdraw() throws Exception {
    long memberId = MemberFixture.insert(jdbc, passwordEncoder, WORKER_EMAIL, "USER", "ACTIVE");
    MockHttpSession withdrawSession = login(WORKER_EMAIL);
    MockHttpSession template = login(WORKER_EMAIL);
    String body = jobBody(LocalDate.now(clock).plusDays(2));
    gateWithdrawWriteUntilRivalWrites();
    doAnswer(this::signalRivalWrote).when(jobMapper).insert(any());

    List<String> results =
        race(
            withdrawRequest(withdrawSession),
            () ->
                withToken(post("/api/jobs"))
                    .session(copyOf(template))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body));

    String withdraw = results.get(0);
    List<String> creates = results.subList(1, results.size());
    int jobs =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM job_post WHERE poster_id = ?", Integer.class, memberId);
    if (withdraw.equals("204")) {
      long accepted = creates.stream().filter(r -> r.equals("201")).count();
      assertThat(accepted).isZero();
      assertThat(creates).allMatch(r -> r.equals("409 INVALID_STATE") || r.equals("401"));
      assertThat(jobs).isZero();
      assertThat(memberStatus(memberId)).isEqualTo("WITHDRAWN");
    } else {
      assertThat(withdraw).isEqualTo("409 WITHDRAW_BLOCKED");
      assertThat(creates).allMatch(r -> r.equals("201"));
      assertThat(jobs).isEqualTo(OTHERS);
      assertThat(memberStatus(memberId)).isEqualTo("ACTIVE");
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_post j JOIN member m ON m.id = j.poster_id"
                    + " WHERE m.status = 'WITHDRAWN' AND j.status = 'OPEN'",
                Integer.class))
        .isZero();
  }

  @Test
  @DisplayName(
      "[MEM-04] ACTIVE 회원이 정보 수정 99건과 탈퇴 1건을 동시에 보내면 탈퇴 성공 1이고 탈퇴 뒤 수정은 409 INVALID_STATE 또는 401이며 최종 name이 탈퇴회원이다")
  void updateVersusWithdraw() throws Exception {
    long memberId = MemberFixture.insert(jdbc, passwordEncoder, WORKER_EMAIL, "USER", "ACTIVE");
    MockHttpSession withdrawSession = login(WORKER_EMAIL);
    MockHttpSession template = login(WORKER_EMAIL);
    doAnswer(this::firstCallWaitsForWithdrawCommit)
        .when(memberMapper)
        .updateProfile(any(), any(), any(), any(), any());

    List<String> results =
        race(
            withdrawRequest(withdrawSession),
            () ->
                withToken(patch("/api/members/me"))
                    .session(copyOf(template))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"박농부\"}"));

    assertThat(results.get(0)).isEqualTo("204");
    List<String> updates = results.subList(1, results.size());
    assertThat(updates).hasSize(OTHERS);
    assertThat(updates)
        .allMatch(r -> r.equals("200") || r.equals("409 INVALID_STATE") || r.equals("401"));
    assertThat(jdbc.queryForObject("SELECT name FROM member WHERE id = ?", String.class, memberId))
        .isEqualTo("탈퇴회원");
    assertThat(memberStatus(memberId)).isEqualTo("WITHDRAWN");
  }

  @Test
  @DisplayName(
      "[MEM-05] 탈퇴가 X의 member를 잠근 채 지원 취소 직전에 멈추고 수락이 job_post를 잠근 뒤 X의 member를 기다릴 때 탈퇴를 진행하면 교착 없이 탈퇴 204, 수락 409 INVALID_STATE이고 지원은 CANCELED(SYSTEM)다")
  void withdrawThenAcceptInForcedOrder() throws Exception {
    long posterId = MemberFixture.insert(jdbc, passwordEncoder, POSTER_EMAIL, "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, passwordEncoder, WORKER_EMAIL, "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    MockHttpSession poster = login(POSTER_EMAIL);
    MockHttpSession worker = login(WORKER_EMAIL);
    CountDownLatch acceptReadsWorker = new CountDownLatch(1);
    doAnswer(
            invocation -> {
              Object result = realCall(invocation);
              acceptReadsWorker.await(GATE_SECONDS, TimeUnit.SECONDS);
              awaitLockWait();
              return result;
            })
        .when(memberMapper)
        .withdraw(any(), any(), any(), any());
    doAnswer(
            invocation -> {
              if (invocation.getArgument(0).equals(workerId)) {
                acceptReadsWorker.countDown();
              }
              return realCall(invocation);
            })
        .when(memberMapper)
        .lockRowForShare(any());
    CountDownLatch withdrawHoldsLock = new CountDownLatch(1);
    doAnswer(
            invocation -> {
              Object result = realCall(invocation);
              if (invocation.getArgument(0).equals(workerId)) {
                withdrawHoldsLock.countDown();
              }
              return result;
            })
        .when(memberMapper)
        .findByIdForUpdate(any());

    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> withdraw =
          executor.submit(() -> perform(withdrawRequest(worker).call(), new CountDownLatch(0)));
      assertThat(withdrawHoldsLock.await(GATE_SECONDS * 5, TimeUnit.SECONDS)).isTrue();
      Future<String> accept =
          executor.submit(() ->
              perform(
                  withToken(post("/api/applications/{id}/accept", applicationId)).session(poster),
                  new CountDownLatch(0)));

      assertThat(withdraw.get()).isEqualTo("204");
      assertThat(accept.get()).isEqualTo("409 INVALID_STATE");
    }
    assertThat(
            jdbc.queryForMap(
                "SELECT status, canceled_by FROM job_application WHERE id = ?", applicationId))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(memberStatus(workerId)).isEqualTo("WITHDRAWN");
  }

  private static void awaitLockWait() {
    JdbcTemplate root =
        new JdbcTemplate(
            new DriverManagerDataSource(
                IntegrationTestBase.jdbcUrl(), "root", IntegrationTestBase.dbPassword()));
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(GATE_SECONDS);
    while (System.nanoTime() < deadline) {
      Integer waits =
          root.queryForObject(
              "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
      if (waits != null && waits > 0) {
        return;
      }
    }
    throw new IllegalStateException("accept did not wait for the member lock");
  }

  private void gateWithdrawWriteUntilRivalWrites() {
    doAnswer(
            invocation -> {
              withdrawReachedWrite.countDown();
              rivalWrote.await(LOCK_HOLD_MILLIS, TimeUnit.MILLISECONDS);
              return realCall(invocation);
            })
        .when(memberMapper)
        .withdraw(any(), any(), any(), any());
    doAnswer(
            invocation -> {
              if (Thread.currentThread() != withdrawThread.get()) {
                withdrawReachedWrite.await(GATE_SECONDS, TimeUnit.SECONDS);
              }
              return realCall(invocation);
            })
        .when(memberMapper)
        .existsActiveWithCredentialVersion(any(), anyInt());
  }

  private Object signalRivalWrote(InvocationOnMock invocation) throws Throwable {
    Object result = realCall(invocation);
    rivalWrote.countDown();
    return result;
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

  private Callable<MockHttpServletRequestBuilder> withdrawRequest(MockHttpSession session) {
    return () ->
        withToken(delete("/api/members/me"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"%s\"}".formatted(PASSWORD));
  }

  private List<String> race(
      Callable<MockHttpServletRequestBuilder> withdraw,
      Callable<MockHttpServletRequestBuilder> other)
      throws Exception {
    List<MockHttpServletRequestBuilder> requests = new ArrayList<>();
    requests.add(withdraw.call());
    for (int i = 0; i < OTHERS; i++) {
      requests.add(other.call());
    }
    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> futures = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(requests.size())) {
      MockHttpServletRequestBuilder withdrawing = requests.get(0);
      futures.add(
          executor.submit(() -> {
            withdrawThread.set(Thread.currentThread());
            return perform(withdrawing, start);
          }));
      for (MockHttpServletRequestBuilder request : requests.subList(1, requests.size())) {
        futures.add(executor.submit(() -> perform(request, start)));
      }
      start.countDown();
      List<String> results = new ArrayList<>();
      for (var f : futures) results.add(f.get());
      return results;
    }
  }

  private String perform(MockHttpServletRequestBuilder request, CountDownLatch start)
      throws Exception {
    start.await();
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

  private static MockHttpSession copyOf(MockHttpSession template) {
    MockHttpSession session = new MockHttpSession();
    String key = HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
    session.setAttribute(key, template.getAttribute(key));
    return session;
  }

  private String memberStatus(long id) {
    return jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, id);
  }

  private static String jobBody(LocalDate workDate) {
    return """
    {"title":"사과 수확 일손 구합니다","regionCode":"47","cropCode":"FRUIT",\
    "workTypeCode":"HARVEST","address":"경북 안동시 임동면 사과로 12","latitude":36.5,"longitude":128.7,"startTime":"08:00",\
    "endTime":"17:00","headcount":3,"dailyWage":120000,"workDates":["%s"]}\
    """
        .formatted(workDate);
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
