package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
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
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationCancelAcceptedConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int PER_SIDE = 50;
  private static final int WAITING = 99;
  private static final int REMAINING_RACE = 20;
  private static final int LIMIT_RACE = 10;
  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  @BeforeEach
  void fixClock() {
    doReturn(NOW).when(clock).instant();
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'cax-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-02] 같은 APPLIED 지원을 구인자 수락 50건과 작업자 취소 50건이 동시에 보내면 취소 성공 1, 수락 성공 0 또는 1이고 최종 CANCELED, accepted_count 0, work_schedule 0행이다")
  void acceptVersusCancel() throws Exception {
    LocalDate today = LocalDate.now(clock);
    long posterId = MemberFixture.insert(jdbc, encoder, "cax-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "cax-worker@farm.com", "USER", "ACTIVE");
    long jobId = job(posterId, 3, today.plusDays(3), today.plusDays(4));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    MockHttpSession worker = login("cax-worker@farm.com");
    MockHttpSession poster = login("cax-poster@farm.com");

    CountDownLatch start = new CountDownLatch(1);
    List<String> accepts = new ArrayList<>();
    List<String> cancels = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(PER_SIDE * 2)) {
      List<Future<String>> acceptFutures = new ArrayList<>();
      List<Future<String>> cancelFutures = new ArrayList<>();
      for (int i = 0; i < PER_SIDE; i++) {
        acceptFutures.add(executor.submit(call("accept", applicationId, poster, start)));
        cancelFutures.add(executor.submit(call("cancel", applicationId, worker, start)));
      }
      start.countDown();
      for (var f : acceptFutures) accepts.add(f.get());
      for (var f : cancelFutures) cancels.add(f.get());
    }

    assertThat(cancels.stream().filter(r -> r.equals("200")).count()).isEqualTo(1);
    assertThat(cancels.stream().filter(r -> r.equals("409 INVALID_STATE")).count())
        .isEqualTo(PER_SIDE - 1);
    assertThat(accepts.stream().filter(r -> r.equals("200")).count()).isBetween(0L, 1L);
    assertThat(
            accepts.stream()
                .filter(r -> !r.equals("200"))
                .allMatch(r -> r.equals("409 INVALID_STATE")))
        .isTrue();
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo("CANCELED");
    assertThat(
            jdbc.queryForObject(
                "SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?",
                Integer.class,
                jobId))
        .isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_schedule", Integer.class)).isZero();
  }

  @Test
  @DisplayName("[APP-02] 근무 대부분이 취소할 지원의 것이고 다른 지원의 근무가 잠겨 있어도 기다리지 않고 취소하며 다른 지원의 근무는 남는다")
  void cancelIgnoresLockedScheduleOfOtherApplication() throws Exception {
    LocalDate today = LocalDate.now(clock);
    long posterId = MemberFixture.insert(jdbc, encoder, "cax-poster@farm.com", "USER", "ACTIVE");
    long otherId = MemberFixture.insert(jdbc, encoder, "cax-other@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "cax-worker@farm.com", "USER", "ACTIVE");
    long other =
        ApplicationFixture.insert(jdbc, job(posterId, 1, today.plusDays(1)), otherId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, other, otherId, today.plusDays(1));
    LocalDate[] dates =
        IntStream.rangeClosed(1, 14).mapToObj(today::plusDays).toArray(LocalDate[]::new);
    long jobId = job(posterId, 1, dates);
    JobFixture.setAcceptedCount(jdbc, jobId, 1);
    long target = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    for (LocalDate date : dates) {
      WorkScheduleFixture.pending(jdbc, target, workerId, date);
    }
    jdbc.execute("ANALYZE TABLE work_schedule");
    MockHttpSession worker = login("cax-worker@farm.com");

    String result =
        new TransactionTemplate(transactionManager)
            .execute(status -> {
              jdbc.queryForList(
                  "SELECT id FROM work_schedule WHERE id = ? FOR UPDATE",
                  WorkScheduleFixture.idOf(jdbc, other, today.plusDays(1)));
              try (var executor = Executors.newSingleThreadExecutor()) {
                return executor.submit(call("cancel", target, worker, new CountDownLatch(0))).get();
              } catch (Exception e) {
                throw new IllegalStateException(e);
              }
            });

    assertThat(result).isEqualTo("200");
    assertThat(jdbc.queryForList("SELECT application_id FROM work_schedule", Long.class))
        .containsExactly(other);
  }

  @Test
  @DisplayName(
      "[APP-02] 정원 3이 찬 CLOSED 공고에서 ACCEPTED 취소 1건과 수락 99건을 동시에 보내면 수락 성공은 0이고 취소로 난 자리를 대기 지원 하나가 승계해 accepted_count 3, CLOSED다")
  void reopenRace() throws Exception {
    LocalDate today = LocalDate.now(clock);
    long posterId = MemberFixture.insert(jdbc, encoder, "cax-poster@farm.com", "USER", "ACTIVE");
    long jobId = job(posterId, 3, today.plusDays(3));
    jdbc.update("UPDATE job_post SET status = 'CLOSED' WHERE id = ?", jobId);
    JobFixture.setAcceptedCount(jdbc, jobId, 3);
    long cancelerId =
        MemberFixture.insert(jdbc, encoder, "cax-canceler@farm.com", "USER", "ACTIVE");
    long cancelTarget = ApplicationFixture.insert(jdbc, jobId, cancelerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, cancelTarget, cancelerId, today.plusDays(3));
    List<Long> waiting = new ArrayList<>();
    for (int i = 0; i < WAITING; i++) {
      long workerId =
          MemberFixture.insert(jdbc, encoder, "cax-w" + i + "@farm.com", "USER", "ACTIVE");
      waiting.add(ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED"));
    }
    MockHttpSession poster = login("cax-poster@farm.com");
    MockHttpSession canceler = login("cax-canceler@farm.com");

    CountDownLatch start = new CountDownLatch(1);
    List<String> cancels = new ArrayList<>();
    List<String> accepts = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(WAITING + 1)) {
      Future<String> cancelFuture = executor.submit(call("cancel", cancelTarget, canceler, start));
      List<Future<String>> acceptFutures = new ArrayList<>();
      for (long id : waiting) {
        acceptFutures.add(executor.submit(call("accept", id, poster, start)));
      }
      start.countDown();
      cancels.add(cancelFuture.get());
      for (var f : acceptFutures) accepts.add(f.get());
    }

    assertThat(cancels).containsExactly("200");
    assertThat(accepts.stream().filter(r -> r.equals("200")).count()).isZero();
    assertThat(
            accepts.stream()
                .filter(r -> !r.equals("200"))
                .allMatch(r -> r.equals("409 HEADCOUNT_FULL") || r.equals("409 INVALID_STATE")))
        .isTrue();
    Map<String, Object> job =
        jdbc.queryForMap(
            "SELECT status, (SELECT MAX(accepted_count) FROM job_post_date d WHERE d.job_post_id ="
                + " job_post.id) AS accepted_count FROM job_post WHERE id = ?",
            jobId);
    int acceptedCount = ((Number) job.get("accepted_count")).intValue();
    assertThat(acceptedCount).isEqualTo(3);
    assertThat(job.get("status")).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName(
      "[APP-01] 최근 7일 안에 구인자가 수락을 2번 취소한 공고에서 구인자가 ACCEPTED 지원 10건을 동시에 취소하면 1건만 200이고 9건은 409 ACCEPT_CANCEL_LIMIT, 구인자의 수락 취소는 3건이다")
  void posterAcceptCancelLimitRace() throws Exception {
    LocalDate today = LocalDate.now(clock);
    long posterId = MemberFixture.insert(jdbc, encoder, "cax-poster@farm.com", "USER", "ACTIVE");
    long jobId = job(posterId, LIMIT_RACE, today.plusDays(3));
    for (int i = 0; i < 2; i++) {
      long workerId =
          MemberFixture.insert(jdbc, encoder, "cax-old" + i + "@farm.com", "USER", "ACTIVE");
      long id = ApplicationFixture.insert(jdbc, jobId, workerId, "CANCELED");
      jdbc.update(
          "UPDATE job_application SET canceled_by = 'POSTER', accepted_at = '2031-03-30 12:00:00',"
              + " canceled_at = '2031-03-31 12:00:00' WHERE id = ?",
          id);
    }
    List<Long> accepted = new ArrayList<>();
    for (int i = 0; i < LIMIT_RACE; i++) {
      long workerId =
          MemberFixture.insert(jdbc, encoder, "cax-a" + i + "@farm.com", "USER", "ACTIVE");
      long id = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
      jdbc.update(
          "UPDATE job_application SET accepted_at = '2031-03-25 10:00:00' WHERE id = ?", id);
      WorkScheduleFixture.pending(jdbc, id, workerId, today.plusDays(3));
      accepted.add(id);
    }
    JobFixture.setAcceptedCount(jdbc, jobId, LIMIT_RACE);
    MockHttpSession poster = login("cax-poster@farm.com");

    CountDownLatch start = new CountDownLatch(1);
    List<String> cancels = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(LIMIT_RACE)) {
      List<Future<String>> futures = new ArrayList<>();
      for (long id : accepted) {
        futures.add(executor.submit(call("cancel", id, poster, start)));
      }
      start.countDown();
      for (var f : futures) cancels.add(f.get());
    }

    assertThat(cancels.stream().filter(r -> r.equals("200")).count()).isEqualTo(1);
    assertThat(cancels.stream().filter(r -> r.equals("409 ACCEPT_CANCEL_LIMIT")).count())
        .isEqualTo(LIMIT_RACE - 1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND status ="
                    + " 'CANCELED' AND canceled_by = 'POSTER' AND accepted_at IS NOT NULL",
                Integer.class,
                jobId))
        .isEqualTo(3);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND status ="
                    + " 'ACCEPTED'",
                Integer.class,
                jobId))
        .isEqualTo(LIMIT_RACE - 1);
  }

  @Test
  @DisplayName(
      "[APP-01] (E-16) 구인자가 처리하지 않은 지난 근무가 있는 지원에 남은 날 취소 20건을 동시에 보내면 1건만 200이고 나머지는 409 INVALID_STATE, 남은 날의 수락 인원은 한 번만 준다")
  void cancelRemainingRace() throws Exception {
    LocalDate today = LocalDate.now(clock);
    long posterId = MemberFixture.insert(jdbc, encoder, "cax-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "cax-worker@farm.com", "USER", "ACTIVE");
    long jobId = job(posterId, 3, today.minusDays(1), today.plusDays(1));
    JobFixture.setAcceptedCount(jdbc, jobId, 2);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today.minusDays(1));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today.plusDays(1));
    MockHttpSession worker = login("cax-worker@farm.com");

    CountDownLatch start = new CountDownLatch(1);
    List<String> results = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(REMAINING_RACE)) {
      List<Future<String>> futures = new ArrayList<>();
      for (int i = 0; i < REMAINING_RACE; i++) {
        futures.add(executor.submit(call("cancel-remaining", applicationId, worker, start)));
      }
      start.countDown();
      for (var f : futures) results.add(f.get());
    }

    assertThat(results.stream().filter(r -> r.equals("200")).count()).isEqualTo(1);
    assertThat(results.stream().filter(r -> r.equals("409 INVALID_STATE")).count())
        .isEqualTo(REMAINING_RACE - 1);
    assertThat(
            jdbc.queryForList(
                "SELECT accepted_count FROM job_post_date WHERE job_post_id = ? ORDER BY work_date",
                Integer.class,
                jobId))
        .containsExactly(2, 1);
    assertThat(
            jdbc.queryForList(
                "SELECT work_date FROM work_schedule WHERE application_id = ?",
                LocalDate.class,
                applicationId))
        .containsExactly(today.minusDays(1));
  }

  private long job(long posterId, int headcount, LocalDate... dates) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(dates));
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, jobId);
    return jobId;
  }

  private Callable<String> call(
      String action, long applicationId, MockHttpSession session, CountDownLatch start) {
    return () -> {
      start.await();
      var response =
          mockMvc
              .perform(
                  withToken(post("/api/applications/{id}/" + action, applicationId))
                      .session(session))
              .andReturn()
              .getResponse();
      if (response.getStatus() == 200) {
        return "200";
      }
      String body = response.getContentAsString();
      for (String code : List.of("INVALID_STATE", "HEADCOUNT_FULL", "ACCEPT_CANCEL_LIMIT")) {
        if (body.contains(code)) {
          return response.getStatus() + " " + code;
        }
      }
      return response.getStatus() + " " + body;
    };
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
