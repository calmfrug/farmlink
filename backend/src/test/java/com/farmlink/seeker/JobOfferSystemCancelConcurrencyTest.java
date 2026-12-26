package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.LockTurns;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class JobOfferSystemCancelConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final long GATE_SECONDS = 10;
  private static final String REASON = "{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void fixClock() {
    doReturn(NOW).when(clock).instant();
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_offer");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'osc-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'osc-%@farm.com'");
  }

  private enum First {
    SUSPEND,
    ACCEPT
  }

  @ParameterizedTest(name = "먼저 잠근 쪽={0}")
  @EnumSource(First.class)
  @DisplayName(
      "[SEK-03] 같은 구직자의 OFFERED 제안에 정지와 수락이 잠금을 다투면 교착이 없고 정지가 먼저면 수락은 409 INVALID_STATE, 수락이 먼저면 ACCEPTED 지원이 남는다")
  void suspendVersusAccept(First first) throws Exception {
    long posterId = member("osc-poster@farm.com", "USER");
    long workerId = member("osc-worker@farm.com", "USER");
    member("osc-admin@farm.com", "ADMIN");
    long jobId = job(posterId);
    long offerId = offer(jobId, posterId, workerId);
    MockHttpSession workerSession = login("osc-worker@farm.com");
    MockHttpSession adminSession = login("osc-admin@farm.com");
    Latches latches = lockWorkerInOrder(first, jobId, workerId);

    List<String> results =
        race(
            call(suspend(adminSession, workerId)),
            call(withToken(post("/api/offers/{id}/accept", offerId)).session(workerSession)));

    assertThat(latches.firstLocked().getCount()).as("먼저 잠그기로 한 쪽이 회원 행을 잠갔다").isZero();
    assertThat(latches.acceptInService().getCount()).as("수락이 공고 잠금까지 왔다").isZero();
    boolean accepted = first == First.ACCEPT;
    assertThat(results).containsExactly("200", accepted ? "200" : "409 INVALID_STATE");
    assertThat(
            jdbc.queryForObject("SELECT status FROM job_offer WHERE id = ?", String.class, offerId))
        .isEqualTo(accepted ? "ACCEPTED" : "CANCELED");
    assertThat(
            count(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND status = 'ACCEPTED'",
                jobId))
        .isEqualTo(accepted ? 1 : 0);
  }

  @RepeatedTest(10)
  @DisplayName(
      "[SEK-03] 두 회원이 서로에게 보낸 OFFERED 제안들이 있을 때 두 회원을 동시에 정지하면 교착 없이 제안이 모두 CANCELED(SYSTEM)이다")
  void crossSuspend() throws Exception {
    long a = member("osc-a@farm.com", "USER");
    long b = member("osc-b@farm.com", "USER");
    member("osc-admin@farm.com", "ADMIN");
    offer(job(a), a, b);
    offer(job(a), a, b);
    offer(job(b), b, a);
    offer(job(b), b, a);
    MockHttpSession adminSession = login("osc-admin@farm.com");

    List<String> results = race(call(suspend(adminSession, a)), call(suspend(adminSession, b)));

    assertThat(results).containsExactly("200", "200");
    assertThat(count("SELECT COUNT(*) FROM job_offer WHERE status = 'OFFERED'")).isZero();
    assertThat(
            count(
                "SELECT COUNT(*) FROM job_offer WHERE status = 'CANCELED' AND canceled_by = 'SYSTEM'"))
        .isEqualTo(4);
  }

  private enum FirstOnPost {
    CANCEL,
    ACCEPT
  }

  @ParameterizedTest(name = "먼저 잠근 쪽={0}")
  @EnumSource(FirstOnPost.class)
  @DisplayName(
      "[SEK-03] OFFERED 제안에 공고 취소와 수락이 잠금을 다투면 교착이 없고 취소가 먼저면 수락은 409 INVALID_STATE, 수락이 먼저면 취소가 그 ACCEPTED 지원까지 취소한다")
  void jobCancelVersusAccept(FirstOnPost first) throws Exception {
    long posterId = member("osc-poster@farm.com", "USER");
    long workerId = member("osc-worker@farm.com", "USER");
    long jobId = job(posterId);
    long offerId = offer(jobId, posterId, workerId);
    MockHttpSession workerSession = login("osc-worker@farm.com");
    MockHttpSession posterSession = login("osc-poster@farm.com");
    LockTurns turns = new LockTurns();
    doAnswer(turns).when(jobMapper).findPostForUpdate(jobId);
    Callable<String> cancel =
        call(
            withToken(post("/api/jobs/{id}/cancel", jobId))
                .session(posterSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"비가 와서 취소합니다.\"}"));
    Callable<String> accept =
        call(withToken(post("/api/offers/{id}/accept", offerId)).session(workerSession));

    boolean accepted = first == FirstOnPost.ACCEPT;
    List<String> results = accepted ? turns.run(accept, cancel) : turns.run(cancel, accept);

    assertThat(results).containsExactly("200", accepted ? "200" : "409 INVALID_STATE");
    assertThat(
            jdbc.queryForObject("SELECT status FROM job_offer WHERE id = ?", String.class, offerId))
        .isEqualTo(accepted ? "ACCEPTED" : "CANCELED");
    assertThat(
            jdbc.queryForList(
                "SELECT status FROM job_application WHERE job_post_id = ?", String.class, jobId))
        .isEqualTo(accepted ? List.of("CANCELED") : List.of());
    assertThat(count("SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?", jobId))
        .isZero();
  }

  private record Latches(CountDownLatch acceptInService, CountDownLatch firstLocked) {}

  private Latches lockWorkerInOrder(First first, long jobId, long workerId) {
    CountDownLatch acceptInService = new CountDownLatch(1);
    CountDownLatch firstLocked = new CountDownLatch(1);
    Answer<Object> lockFirst =
        invocation -> {
          Object locked = callReal(invocation);
          firstLocked.countDown();
          acceptInService.await(GATE_SECONDS, TimeUnit.SECONDS);
          return locked;
        };
    Answer<Object> lockSecond =
        invocation -> {
          firstLocked.await(GATE_SECONDS, TimeUnit.SECONDS);
          return callReal(invocation);
        };
    doAnswer(
            invocation -> {
              Object job = callReal(invocation);
              acceptInService.countDown();
              return job;
            })
        .when(jobMapper)
        .findPostForUpdate(jobId);
    doAnswer(first == First.SUSPEND ? lockFirst : lockSecond)
        .when(memberMapper)
        .lockRowForUpdate(workerId);
    doAnswer(first == First.ACCEPT ? lockFirst : lockSecond)
        .when(memberMapper)
        .lockRowForShare(workerId);
    return new Latches(acceptInService, firstLocked);
  }

  private static Object callReal(InvocationOnMock invocation) throws Throwable {
    return Mockito.mockingDetails(invocation.getMock())
        .getMockCreationSettings()
        .getDefaultAnswer()
        .answer(invocation);
  }

  private MockHttpServletRequestBuilder suspend(MockHttpSession session, long memberId) {
    return withToken(post("/api/admin/members/{id}/suspend", memberId))
        .session(session)
        .contentType(MediaType.APPLICATION_JSON)
        .content(REASON);
  }

  private List<String> race(Callable<String> first, Callable<String> second) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> a =
          executor.submit(() -> {
            start.await(GATE_SECONDS, TimeUnit.SECONDS);
            return first.call();
          });
      Future<String> b =
          executor.submit(() -> {
            start.await(GATE_SECONDS, TimeUnit.SECONDS);
            return second.call();
          });
      start.countDown();
      return List.of(a.get(), b.get());
    }
  }

  private Callable<String> call(MockHttpServletRequestBuilder request) {
    return () -> {
      var response = mockMvc.perform(request).andReturn().getResponse();
      int status = response.getStatus();
      if (status < 300) {
        return String.valueOf(status);
      }
      String body = response.getContentAsString();
      return body.contains("\"INVALID_STATE\"") ? status + " INVALID_STATE" : status + " " + body;
    };
  }

  private long member(String email, String type) {
    return MemberFixture.insert(jdbc, passwordEncoder, email, type, "ACTIVE");
  }

  private long job(long posterId) {
    return JobFixture.insert(jdbc, posterId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(5)));
  }

  private long offer(long jobId, long posterId, long workerId) {
    List<Long> existing =
        jdbc.queryForList("SELECT id FROM seeker_post WHERE member_id = ?", Long.class, workerId);
    long postId =
        existing.isEmpty()
            ? SeekerPostFixture.insert(
                jdbc, workerId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(2)))
            : existing.get(0);
    return JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
  }

  private int count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Integer.class, args);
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
