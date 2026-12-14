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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class ApplicationCancelConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int PER_SIDE = 50;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member WHERE email IN ('cancel-poster@farm.com', 'cancel-worker@farm.com')");
  }

  @Test
  @DisplayName(
      "[APP-01] 같은 APPLIED 지원을 작업자 50건과 구인자 50건이 동시에 취소하면 성공 1, INVALID_STATE 99이고 canceled_by는 성공한 쪽이다")
  void cancelRace() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "cancel-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "cancel-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    MockHttpSession worker = login("cancel-worker@farm.com");
    MockHttpSession poster = login("cancel-poster@farm.com");

    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> futures = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(PER_SIDE * 2)) {
      for (int i = 0; i < PER_SIDE; i++) {
        futures.add(executor.submit(cancel(applicationId, worker, "APPLICANT", start)));
        futures.add(executor.submit(cancel(applicationId, poster, "POSTER", start)));
      }
      start.countDown();
      List<String> results = new ArrayList<>();
      for (var f : futures) results.add(f.get());

      List<String> successes = results.stream().filter(r -> r.startsWith("200")).toList();
      assertThat(successes).hasSize(1);
      assertThat(results.stream().filter(r -> r.equals("409 INVALID_STATE")).count())
          .isEqualTo(PER_SIDE * 2 - 1);
      assertThat(
              jdbc.queryForObject(
                  "SELECT canceled_by FROM job_application WHERE id = ?",
                  String.class,
                  applicationId))
          .isEqualTo(successes.get(0).substring("200 ".length()));
    }
  }

  private Callable<String> cancel(
      long applicationId, MockHttpSession session, String side, CountDownLatch start) {
    return () -> {
      start.await();
      var response =
          mockMvc
              .perform(
                  withToken(post("/api/applications/{id}/cancel", applicationId)).session(session))
              .andReturn()
              .getResponse();
      if (response.getStatus() == 200) {
        return "200 " + side;
      }
      return response.getStatus()
          + (response.getContentAsString().contains("INVALID_STATE")
              ? " INVALID_STATE"
              : " " + response.getContentAsString());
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
