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
import com.farmlink.support.WorkScheduleFixture;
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

class JobAdminConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int ROUNDS = 20;
  private static final String BODY = "{\"reason\":\"사진이 부족합니다.\"}";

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
    jdbc.update("DELETE FROM member WHERE email LIKE 'race-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[JOB-04] 지원이 있는 OPEN 공고에 관리자의 내리기 1건과 구인자의 취소 1건을 동시에 20번 반복해 보내면 교착 없이 성공 1, 늦은 쪽은 409 INVALID_STATE이고 최종 상태는 성공한 쪽이다")
  void hideAndCancelRace() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "race-poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "race-admin@farm.com", "ADMIN", "ACTIVE");
    long applied = MemberFixture.insert(jdbc, encoder, "race-w1@farm.com", "USER", "ACTIVE");
    long accepted = MemberFixture.insert(jdbc, encoder, "race-w2@farm.com", "USER", "ACTIVE");
    MockHttpSession admin = login("race-admin@farm.com");
    MockHttpSession poster = login("race-poster@farm.com");
    LocalDate day = LocalDate.now(clock).plusDays(3);

    for (int round = 0; round < ROUNDS; round++) {
      long jobId =
          JobFixture.insert(
              jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(day));
      jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
      ApplicationFixture.insert(jdbc, jobId, applied, "APPLIED");
      long acceptedId = ApplicationFixture.insert(jdbc, jobId, accepted, "ACCEPTED");
      WorkScheduleFixture.pending(jdbc, acceptedId, accepted, day);

      CountDownLatch start = new CountDownLatch(1);
      List<String> results = new ArrayList<>();
      try (var executor = Executors.newFixedThreadPool(2)) {
        Future<String> hide =
            executor.submit(call("/api/admin/jobs/" + jobId + "/hide", admin, start));
        Future<String> cancel =
            executor.submit(call("/api/jobs/" + jobId + "/cancel", poster, start));
        start.countDown();
        results.add(hide.get());
        results.add(cancel.get());
      }

      String finalStatus =
          jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId);
      assertThat(results).containsExactlyInAnyOrder("200", "409 INVALID_STATE");
      assertThat(finalStatus).isEqualTo(results.get(0).equals("200") ? "HIDDEN" : "CANCELED");
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND status <>"
                      + " 'CANCELED'",
                  Integer.class,
                  jobId))
          .isZero();
    }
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
                      .content(BODY))
              .andReturn()
              .getResponse();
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
