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

class ApplicationApplyConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int THREADS = 100;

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
        "DELETE FROM member WHERE email IN ('race-poster@farm.com', 'race-worker@farm.com')");
  }

  @Test
  @DisplayName("[APP-01] 한 작업자가 같은 공고에 지원 100건을 동시에 보내면 성공 1, DUPLICATE 99이고 APPLIED 행은 1개다")
  void sameWorkerAppliesConcurrently() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "race-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "race-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    MockHttpSession worker = login();

    CountDownLatch start = new CountDownLatch(1);
    List<String> results = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(THREADS)) {
      List<Future<String>> futures = new ArrayList<>();
      for (int i = 0; i < THREADS; i++) {
        futures.add(executor.submit(apply(jobId, worker, start)));
      }
      start.countDown();
      for (var f : futures) results.add(f.get());
    }

    assertThat(results.stream().filter(r -> r.equals("201")).count()).isEqualTo(1);
    assertThat(results.stream().filter(r -> r.equals("409 DUPLICATE")).count())
        .isEqualTo(THREADS - 1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND applicant_id = ?"
                    + " AND status = 'APPLIED'",
                Integer.class,
                jobId,
                workerId))
        .isEqualTo(1);
  }

  private Callable<String> apply(long jobId, MockHttpSession worker, CountDownLatch start) {
    String requestBody = ApplicationFixture.applyBody(jdbc, jobId);
    return () -> {
      start.await();
      var response =
          mockMvc
              .perform(
                  withToken(post("/api/jobs/{id}/applications", jobId))
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(requestBody)
                      .session(worker))
              .andReturn()
              .getResponse();
      String body = response.getContentAsString();
      return response.getStatus() == 201
          ? "201"
          : response.getStatus() + (body.contains("DUPLICATE") ? " DUPLICATE" : " " + body);
    };
  }

  private MockHttpSession login() throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\"race-worker@farm.com\",\"password\":\"%s\"}"
                            .formatted(PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
