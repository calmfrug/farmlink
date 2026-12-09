package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class ApplicationAcceptConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int APPLICANTS = 100;
  private static final int PER_SIDE = 50;
  private static final String POSTER_EMAIL = "accept-poster@farm.com";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'accept-%@farm.com'");
  }

  @RepeatedTest(value = 3, name = "{displayName} {currentRepetition}/{totalRepetitions}")
  @DisplayName(
      "[APP-02] 정원 5, 수락 4인 공고에 APPLIED 지원 100건을 동시에 수락하면 성공 1, HEADCOUNT_FULL 99, accepted_count == headcount, 공고 CLOSED, work_schedule은 1명분만 늘어난다")
  void acceptRace() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, POSTER_EMAIL, "USER", "ACTIVE");
    long jobId = openJob(posterId, 5, 4);
    List<Long> applicationIds = new ArrayList<>();
    for (int i = 0; i < APPLICANTS; i++) {
      long workerId =
          MemberFixture.insert(jdbc, encoder, "accept-w" + i + "@farm.com", "USER", "ACTIVE");
      applicationIds.add(ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED"));
    }
    MockHttpSession poster = login(POSTER_EMAIL);

    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> futures = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(APPLICANTS)) {
      for (long applicationId : applicationIds) {
        futures.add(executor.submit(call("accept", applicationId, poster, "ACCEPTED", start)));
      }
      start.countDown();
      List<String> results = new ArrayList<>();
      for (var f : futures) results.add(f.get());

      assertThat(results.stream().filter(r -> r.equals("200 ACCEPTED")).count()).isEqualTo(1);
      assertThat(results.stream().filter(r -> r.equals("409 HEADCOUNT_FULL")).count())
          .isEqualTo(APPLICANTS - 1);
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT accepted_count FROM job_post WHERE id = ?", Integer.class, jobId))
        .isEqualTo(5);
    assertThat(jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("CLOSED");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_schedule", Integer.class))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE status = 'ACCEPTED'", Integer.class))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[APP-02] 같은 APPLIED 지원에 수락 50건과 거절 50건을 동시에 보내면 성공 1, INVALID_STATE 99이고 최종 상태가 성공한 쪽과 일치한다")
  void acceptVersusRejectRace() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, POSTER_EMAIL, "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "accept-worker@farm.com", "USER", "ACTIVE");
    long jobId = openJob(posterId, 3, 0);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    MockHttpSession poster = login(POSTER_EMAIL);

    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> futures = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(PER_SIDE * 2)) {
      for (int i = 0; i < PER_SIDE; i++) {
        futures.add(executor.submit(call("accept", applicationId, poster, "ACCEPTED", start)));
        futures.add(executor.submit(call("reject", applicationId, poster, "REJECTED", start)));
      }
      start.countDown();
      List<String> results = new ArrayList<>();
      for (var f : futures) results.add(f.get());

      List<String> successes = results.stream().filter(r -> r.startsWith("200")).toList();
      assertThat(successes).hasSize(1);
      assertThat(results.stream().filter(r -> r.equals("409 INVALID_STATE")).count())
          .isEqualTo(PER_SIDE * 2 - 1);
      String winner = successes.get(0).substring("200 ".length());
      assertThat(
              jdbc.queryForObject(
                  "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
          .isEqualTo(winner);
      int expectedCount = winner.equals("ACCEPTED") ? 1 : 0;
      assertThat(
              jdbc.queryForObject(
                  "SELECT accepted_count FROM job_post WHERE id = ?", Integer.class, jobId))
          .isEqualTo(expectedCount);
      assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_schedule", Integer.class))
          .isEqualTo(expectedCount);
    }
  }

  private long openJob(long posterId, int headcount, int accepted) {
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    jdbc.update(
        "UPDATE job_post SET headcount = ?, accepted_count = ? WHERE id = ?",
        headcount,
        accepted,
        jobId);
    return jobId;
  }

  private Callable<String> call(
      String action,
      long applicationId,
      MockHttpSession session,
      String side,
      CountDownLatch start) {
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
        return "200 " + side;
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
