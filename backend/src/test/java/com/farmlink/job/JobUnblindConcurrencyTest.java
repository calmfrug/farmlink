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

class JobUnblindConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int ROUNDS = 20;
  private static final String HIDE_BODY = "{\"reason\":\"사진이 부족합니다.\"}";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'ubc-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[RPT-09] 같은 가려진 공고에 관리자 두 명이 다시 보이기를 동시에 보내면 하나는 200, 하나는 409 INVALID_STATE이고 JOB_UNBLINDED는 1건이다")
  void twoAdminsUnblind() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "ubc-poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "ubc-admin1@farm.com", "ADMIN", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "ubc-admin2@farm.com", "ADMIN", "ACTIVE");
    MockHttpSession admin1 = login("ubc-admin1@farm.com");
    MockHttpSession admin2 = login("ubc-admin2@farm.com");

    for (int round = 0; round < ROUNDS; round++) {
      long jobId = blindedJob(posterId);
      CountDownLatch start = new CountDownLatch(1);
      List<String> results = new ArrayList<>();
      try (var executor = Executors.newFixedThreadPool(2)) {
        Future<String> first = executor.submit(call(unblindUrl(jobId), admin1, start, null));
        Future<String> second = executor.submit(call(unblindUrl(jobId), admin2, start, null));
        start.countDown();
        results.add(first.get());
        results.add(second.get());
      }

      assertThat(results).containsExactlyInAnyOrder("200", "409 INVALID_STATE");
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification WHERE type = 'JOB_UNBLINDED'"
                      + " AND job_post_id = ?",
                  Integer.class,
                  jobId))
          .isEqualTo(1);
    }
  }

  @Test
  @DisplayName(
      "[RPT-09] 가려진 공고에 관리자의 다시 보이기와 내리기를 동시에 20번 반복해 보내면 교착 없이 내리기는 200이고 최종 status는 HIDDEN이며 다시 보이기는 200 또는 409 INVALID_STATE다")
  void unblindAndHideRace() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "ubc-poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "ubc-admin1@farm.com", "ADMIN", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "ubc-admin2@farm.com", "ADMIN", "ACTIVE");
    MockHttpSession admin1 = login("ubc-admin1@farm.com");
    MockHttpSession admin2 = login("ubc-admin2@farm.com");

    for (int round = 0; round < ROUNDS; round++) {
      long jobId = blindedJob(posterId);
      CountDownLatch start = new CountDownLatch(1);
      String unblind;
      String hide;
      try (var executor = Executors.newFixedThreadPool(2)) {
        Future<String> unblindResult =
            executor.submit(call(unblindUrl(jobId), admin1, start, null));
        Future<String> hideResult =
            executor.submit(call("/api/admin/jobs/" + jobId + "/hide", admin2, start, HIDE_BODY));
        start.countDown();
        unblind = unblindResult.get();
        hide = hideResult.get();
      }

      assertThat(hide).isEqualTo("200");
      assertThat(unblind).isIn("200", "409 INVALID_STATE");
      assertThat(
              jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId))
          .isEqualTo("HIDDEN");
    }
  }

  private long blindedJob(long posterId) {
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", LocalDateTime.now(), jobId);
    return jobId;
  }

  private static String unblindUrl(long jobId) {
    return "/api/admin/jobs/" + jobId + "/unblind";
  }

  private Callable<String> call(
      String url, MockHttpSession session, CountDownLatch start, String body) {
    return () -> {
      start.await();
      var request = withToken(post(url)).session(session);
      if (body != null) {
        request = request.contentType(MediaType.APPLICATION_JSON).content(body);
      }
      var response = mockMvc.perform(request).andReturn().getResponse();
      if (response.getStatus() == 200) {
        return "200";
      }
      String content = response.getContentAsString();
      return response.getStatus()
          + (content.contains("INVALID_STATE") ? " INVALID_STATE" : " " + content);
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
