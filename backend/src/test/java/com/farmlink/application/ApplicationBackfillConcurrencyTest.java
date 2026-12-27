package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class ApplicationBackfillConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int ROUNDS = 10;
  private static final int PAST_SCHEDULES = 200;
  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long aId;
  private long bId;
  private long cId;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession workerA;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "bf-poster@farm.com", "USER", "ACTIVE");
    aId = MemberFixture.insert(jdbc, encoder, "bf-a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "bf-b@farm.com", "USER", "ACTIVE");
    cId = MemberFixture.insert(jdbc, encoder, "bf-c@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "bf-admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("bf-poster@farm.com");
    workerA = login("bf-a@farm.com");
    admin = login("bf-admin@farm.com");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN (SELECT id FROM member WHERE email LIKE"
            + " 'bf-%@farm.com') OR admin_id IN (SELECT id FROM member WHERE email LIKE"
            + " 'bf-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'bf-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-02] 취소로 난 자리를 대기 지원 B와 구인자가 직접 수락하는 C가 함께 노리면 수락 인원은 모집 인원을 넘지 않고 정확히 하나만 그 자리를 얻는다")
  void backfillVersusDirectAccept() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      LocalDate d1 = today.plusDays(2L + 2 * round);
      LocalDate d2 = d1.plusDays(1);
      long jobId = job(1, d1, d2);
      long a = accepted(jobId, aId, d1);
      long b = applied(jobId, bId, d1);
      long c = applied(jobId, cId, d1);

      List<String> results = race(call("cancel", a, workerA), call("accept", c, poster));

      assertThat(results.get(0)).isEqualTo("200");
      assertThat(results.get(1)).isIn("200", "409 HEADCOUNT_FULL", "409 INVALID_STATE");
      assertThat(
              jdbc.queryForObject(
                  "SELECT accepted_count FROM job_post_date WHERE job_post_id = ? AND work_date = ?",
                  Integer.class,
                  jobId,
                  d1))
          .isEqualTo(1);
      List<String> statuses = List.of(statusOf(b), statusOf(c));
      assertThat(statuses.stream().filter("ACCEPTED"::equals).count()).isEqualTo(1);
      assertThat(statuses).contains("APPLIED");
    }
  }

  @Test
  @DisplayName(
      "[APP-05] 후보 B의 지원자 정지와 A의 취소를 동시에 보내면 교착 없이 B는 ACCEPTED 아니면 CANCELED(SYSTEM)이고 근무가 B의 상태와 맞는다")
  void backfillVersusSuspend() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      jdbc.update("UPDATE member SET status = 'ACTIVE' WHERE id = ?", bId);
      LocalDate d1 = today.plusDays(2L + 2 * round);
      long jobId = job(1, d1);
      long a = accepted(jobId, aId, d1);
      long b = applied(jobId, bId, d1);

      List<String> results = race(call("cancel", a, workerA), suspend(bId));

      assertThat(results).containsExactly("200", "200");
      int schedules =
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?", Integer.class, b);
      String status = statusOf(b);
      assertThat(status).isIn("ACCEPTED", "CANCELED");
      assertThat(schedules).isEqualTo(status.equals("ACCEPTED") ? 1 : 0);
      if (status.equals("CANCELED")) {
        assertThat(
                jdbc.queryForObject(
                    "SELECT canceled_by FROM job_application WHERE id = ?", String.class, b))
            .isEqualTo("SYSTEM");
      }
    }
  }

  @Test
  @DisplayName(
      "[APP-05] 후보 B가 같은 날짜의 다른 공고 수락과 A의 취소를 동시에 받으면 B의 근무는 한 공고에만 있고 다른 쪽은 SCHEDULE_CONFLICT 또는 건너뜀이다")
  void backfillVersusOtherJobAccept() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      LocalDate d1 = today.plusDays(2L + 2 * round);
      long jobId = job(1, d1);
      long a = accepted(jobId, aId, d1);
      long b = applied(jobId, bId, d1);
      long otherJob = job(1, d1);
      long otherApplication = applied(otherJob, bId, d1);

      List<String> results =
          race(call("cancel", a, workerA), call("accept", otherApplication, poster));

      assertThat(results.get(0)).isEqualTo("200");
      assertThat(results.get(1)).isIn("200", "409 SCHEDULE_CONFLICT");
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM work_schedule WHERE worker_id = ? AND work_date = ?",
                  Integer.class,
                  bId,
                  d1))
          .isEqualTo(1);
      assertThat(
              List.of(statusOf(b), statusOf(otherApplication)).stream()
                  .filter("ACCEPTED"::equals)
                  .count())
          .isEqualTo(1);
    }
  }

  @Test
  @DisplayName(
      "[APP-05] (E-28) 같은 날 서로의 공고에 대기 중인 두 작업자가 수락된 지원을 동시에 취소하면(반복) 교착 없이 둘 다 200이고 한 사람만 상대의 공고에 자동 수락된다")
  void crossedCancels() throws Exception {
    MockHttpSession workerB = login("bf-b@farm.com");
    fillPastSchedules();
    for (int round = 0; round < ROUNDS; round++) {
      LocalDate d1 = today.plusDays(2L + round);
      long jobOfA = job(1, d1);
      long jobOfB = job(1, d1);
      long a = accepted(jobOfA, aId, d1);
      long b = accepted(jobOfB, bId, d1);
      long aWaiting = applied(jobOfB, aId, d1);
      long bWaiting = applied(jobOfA, bId, d1);

      List<String> results = race(call("cancel", a, workerA), call("cancel", b, workerB));

      assertThat(results).containsExactly("200", "200");
      assertThat(List.of(statusOf(a), statusOf(b))).containsOnly("CANCELED");
      assertThat(List.of(statusOf(aWaiting), statusOf(bWaiting)))
          .containsExactlyInAnyOrder("ACCEPTED", "APPLIED");
    }
  }

  @Test
  @DisplayName(
      "[APP-05] A의 취소가 지원을 읽은 뒤 공고 잠금을 얻기 전에 A가 수락되면, 취소는 A를 CANCELED로 바꾸고 A가 채운 날짜를 기다리던 B를 자동 수락한다")
  void acceptedWhileCancelWaitsForJobLock() throws Exception {
    LocalDate d1 = today.plusDays(2);
    long jobId = job(1, d1);
    long a = applied(jobId, aId, d1);
    long b = applied(jobId, bId, d1);
    AtomicBoolean canceling = new AtomicBoolean();
    AtomicReference<String> acceptResult = new AtomicReference<>();
    doAnswer(
            invocation -> {
              if (canceling.compareAndSet(false, true)) {
                try (var executor = Executors.newSingleThreadExecutor()) {
                  acceptResult.set(executor.submit(call("accept", a, poster)).get());
                }
              }
              return mockingDetails(invocation.getMock())
                  .getMockCreationSettings()
                  .getDefaultAnswer()
                  .answer(invocation);
            })
        .when(jobMapper)
        .findPostForUpdate(jobId);

    String cancelResult = call("cancel", a, workerA).call();

    assertThat(acceptResult.get()).isEqualTo("200");
    assertThat(cancelResult).isEqualTo("200");
    assertThat(statusOf(a)).isEqualTo("CANCELED");
    assertThat(statusOf(b)).isEqualTo("ACCEPTED");
  }

  @Test
  @DisplayName(
      "[APP-05] 대기자가 겹치는 두 공고의 취소, 대기자 직접 수락, 대기자 정지가 함께 와도(반복) 교착 없이 공고마다 한 명만 수락되고 한 사람은 하루에 한 공고만 얻는다")
  void overlappingWaitingWithAcceptAndSuspend() throws Exception {
    long laterPosterId = member("bf-poster2@farm.com");
    long dId = member("bf-d@farm.com");
    long eId = member("bf-e@farm.com");
    MockHttpSession laterPoster = login("bf-poster2@farm.com");
    MockHttpSession workerE = login("bf-e@farm.com");
    List<Long> waiters = List.of(dId, bId, cId, member("bf-f@farm.com"));
    for (int round = 0; round < ROUNDS; round++) {
      jdbc.update("UPDATE member SET status = 'ACTIVE' WHERE id = ?", dId);
      LocalDate d1 = today.plusDays(2L + round);
      long jobOne = job(1, d1);
      long jobTwo = job(1, d1);
      jdbc.update("UPDATE job_post SET poster_id = ? WHERE id = ?", laterPosterId, jobTwo);
      long a = accepted(jobOne, aId, d1);
      long e = accepted(jobTwo, eId, d1);
      List<Long> one = waiters.stream().map(id -> applied(jobOne, id, d1)).toList();
      List<Long> two = waiters.reversed().stream().map(id -> applied(jobTwo, id, d1)).toList();

      List<String> results =
          race(
              call("cancel", a, workerA),
              call("cancel", e, workerE),
              call("accept", two.getLast(), laterPoster),
              suspend(dId));

      assertThat(List.of(results.get(0), results.get(1), results.get(3))).containsOnly("200");
      assertThat(results.get(2))
          .isIn("200", "409 HEADCOUNT_FULL", "409 INVALID_STATE", "409 SCHEDULE_CONFLICT");
      assertThat(one.stream().filter(id -> statusOf(id).equals("ACCEPTED"))).hasSize(1);
      assertThat(two.stream().filter(id -> statusOf(id).equals("ACCEPTED"))).hasSize(1);
      assertThat(List.of(acceptedCount(jobOne), acceptedCount(jobTwo))).containsOnly(1);
      assertThat(
              jdbc.queryForList(
                  "SELECT worker_id FROM work_schedule WHERE work_date = ?", Long.class, d1))
          .hasSize(2)
          .doesNotHaveDuplicates();
    }
  }

  private int acceptedCount(long jobId) {
    return JobFixture.acceptedCount(jdbc, jobId);
  }

  private long member(String email) {
    return MemberFixture.insert(jdbc, encoder, email, "USER", "ACTIVE");
  }

  @SafeVarargs
  private List<String> race(Callable<String>... calls) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(calls.length)) {
      List<Future<String>> futures = new ArrayList<>();
      for (Callable<String> call : calls) {
        futures.add(
            executor.submit(() -> {
              start.await();
              return call.call();
            }));
      }
      start.countDown();
      List<String> results = new ArrayList<>();
      for (Future<String> future : futures) {
        results.add(future.get());
      }
      return results;
    }
  }

  private Callable<String> call(String action, long applicationId, MockHttpSession session) {
    return () -> result(post("/api/applications/{id}/" + action, applicationId), session, null);
  }

  private Callable<String> suspend(long memberId) {
    return () ->
        result(
            post("/api/admin/members/" + memberId + "/suspend"),
            admin,
            "{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}");
  }

  private String result(
      org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder,
      MockHttpSession session,
      String body)
      throws Exception {
    var request = withToken(builder).session(session);
    if (body != null) {
      request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
    var response = mockMvc.perform(request).andReturn().getResponse();
    if (response.getStatus() == 200) {
      return "200";
    }
    String content = response.getContentAsString();
    for (String code : List.of("INVALID_STATE", "HEADCOUNT_FULL", "SCHEDULE_CONFLICT")) {
      if (content.contains(code)) {
        return response.getStatus() + " " + code;
      }
    }
    return response.getStatus() + " " + content;
  }

  private long job(int headcount, LocalDate... dates) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(dates));
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, jobId);
    return jobId;
  }

  private long accepted(long jobId, long workerId, LocalDate date) {
    long id = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED", List.of(date));
    jdbc.update(
        "UPDATE job_application SET accepted_at = '2031-03-25 10:00:00', decided_at ="
            + " '2031-03-25 10:00:00' WHERE id = ?",
        id);
    WorkScheduleFixture.pending(jdbc, id, workerId, date);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ? AND work_date = ?",
        jobId,
        date);
    return id;
  }

  private void fillPastSchedules() {
    long finished =
        ApplicationFixture.insert(
            jdbc, JobFixture.insert(jdbc, posterId, "COMPLETED"), aId, "COMPLETED");
    for (int i = 1; i <= PAST_SCHEDULES; i++) {
      WorkScheduleFixture.attended(jdbc, finished, aId, today.minusDays(i), "POSTER");
    }
    jdbc.execute("ANALYZE TABLE work_schedule");
  }

  private long applied(long jobId, long workerId, LocalDate date) {
    return ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", List.of(date));
  }

  private String statusOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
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
