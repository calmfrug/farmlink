package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class JobAdminConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int EACH = 50;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member WHERE email IN ('race-admin@farm.com', 'race-poster@farm.com')");
  }

  @Test
  @DisplayName(
      "[JOB-04] 같은 PENDING 공고에 승인 50건과 반려 50건을 동시에 보내면 성공 1, INVALID_STATE 99이고 최종 상태는 성공한 쪽이다")
  void approveAndRejectRace() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "race-poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "race-admin@farm.com", "ADMIN", "ACTIVE");
    MockHttpSession admin = login();
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "PENDING",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));

    CountDownLatch start = new CountDownLatch(1);
    List<Callable<String>> calls = new ArrayList<>();
    for (int i = 0; i < EACH; i++) {
      calls.add(call("approve", jobId, admin, null, start));
      calls.add(call("reject", jobId, admin, "{\"reason\":\"사진 부족\"}", start));
    }

    List<String> results;
    try (var executor = Executors.newFixedThreadPool(2 * EACH)) {
      var futures = new ArrayList<java.util.concurrent.Future<String>>();
      for (var c : calls) futures.add(executor.submit(c));
      start.countDown();
      results = new ArrayList<>();
      for (var f : futures) results.add(f.get());
    }

    List<String> successes = results.stream().filter(r -> r.startsWith("200")).toList();
    assertThat(successes).hasSize(1);
    assertThat(results.stream().filter(r -> r.equals("409 INVALID_STATE")).count())
        .isEqualTo(2L * EACH - 1);
    String finalStatus =
        jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId);
    assertThat(finalStatus).isEqualTo(successes.get(0).substring(4));
  }

  private Callable<String> call(
      String action, long jobId, MockHttpSession admin, String body, CountDownLatch start) {
    return () -> {
      start.await();
      var request =
          withToken(post("/api/admin/jobs/{id}/" + action, jobId))
              .session(admin)
              .contentType(MediaType.APPLICATION_JSON);
      var response =
          mockMvc.perform(body == null ? request : request.content(body)).andReturn().getResponse();
      String content = response.getContentAsString();
      if (response.getStatus() == 200) {
        return "200 " + (content.contains("\"status\":\"OPEN\"") ? "OPEN" : "REJECTED");
      }
      return response.getStatus() + (content.contains("INVALID_STATE") ? " INVALID_STATE" : "");
    };
  }

  private MockHttpSession login() throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\"race-admin@farm.com\",\"password\":\"%s\"}"
                            .formatted(PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
