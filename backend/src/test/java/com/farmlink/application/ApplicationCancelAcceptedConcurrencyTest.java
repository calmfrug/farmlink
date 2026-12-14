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

class ApplicationCancelAcceptedConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int PER_SIDE = 50;
  private static final int WAITING = 99;
  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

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
  @DisplayName(
      "[APP-02] 정원 3이 찬 CLOSED 공고에서 ACCEPTED 취소 1건과 수락 99건을 동시에 보내면 수락 성공은 0 또는 1이고 최종 accepted_count <= headcount이며 가득 차면 CLOSED, 아니면 OPEN이다")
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
    assertThat(accepts.stream().filter(r -> r.equals("200")).count()).isBetween(0L, 1L);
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
    assertThat(acceptedCount).isLessThanOrEqualTo(3);
    assertThat(job.get("status")).isEqualTo(acceptedCount == 3 ? "CLOSED" : "OPEN");
    assertThat(acceptedCount)
        .isEqualTo(2 + (int) accepts.stream().filter(r -> r.equals("200")).count());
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
      for (String code : List.of("INVALID_STATE", "HEADCOUNT_FULL")) {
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
