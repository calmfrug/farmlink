package com.farmlink.job;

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

class JobCancelConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int ACCEPTS = 99;
  private static final String POSTER_EMAIL = "jcancel-poster@farm.com";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'jcancel-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[JOB-05] 정원 50, 오늘 < 첫 작업일인 OPEN 공고에 APPLIED 지원 99건이 있을 때 공고 취소 1건과 수락 99건을 동시에 보내면 취소 성공 1이고 최종 공고 CANCELED, ACCEPTED 지원 0건, accepted_count 0, work_schedule 0행이다")
  void cancelVersusAcceptRace() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, POSTER_EMAIL, "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    jdbc.update("UPDATE job_post SET headcount = 50 WHERE id = ?", jobId);
    List<Long> applicationIds = new ArrayList<>();
    for (int i = 0; i < ACCEPTS; i++) {
      long workerId =
          MemberFixture.insert(jdbc, encoder, "jcancel-w" + i + "@farm.com", "USER", "ACTIVE");
      applicationIds.add(ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED"));
    }
    MockHttpSession poster = login(POSTER_EMAIL);

    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> futures = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(ACCEPTS + 1)) {
      futures.add(executor.submit(call("/api/jobs/" + jobId + "/cancel", poster, start)));
      for (long applicationId : applicationIds) {
        futures.add(
            executor.submit(call("/api/applications/" + applicationId + "/accept", poster, start)));
      }
      start.countDown();
      List<String> results = new ArrayList<>();
      for (var f : futures) results.add(f.get());

      assertThat(results.get(0)).isEqualTo("200");
      assertThat(results.subList(1, results.size()))
          .allMatch(r ->
              r.equals("200") || r.equals("409 INVALID_STATE") || r.equals("409 HEADCOUNT_FULL"));
    }

    assertThat(jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("CANCELED");
    assertThat(
            jdbc.queryForObject(
                "SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?",
                Integer.class,
                jobId))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE status = 'ACCEPTED'", Integer.class))
        .isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_schedule", Integer.class)).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND status <>"
                    + " 'CANCELED'",
                Integer.class,
                jobId))
        .isZero();
  }

  private Callable<String> call(String url, MockHttpSession session, CountDownLatch start) {
    return () -> {
      start.await();
      var response =
          mockMvc
              .perform(
                  withToken(post(url))
                      .session(session)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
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
