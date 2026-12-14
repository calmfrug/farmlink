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

class ApplicationRejectSuspendConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int ROUNDS = 30;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN (SELECT id FROM member WHERE email LIKE"
            + " 'rs-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'rs-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[NOT-02] 같은 APPLIED 지원에 구인자 거절과 그 작업자 정지를 동시에 보내기를 반복해도 교착(409 CONFLICT_RETRY)이 없다 (ADR-039)")
  void rejectVersusSuspendHasNoDeadlock() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "rs-poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "rs-admin@farm.com", "ADMIN", "ACTIVE");
    MockHttpSession poster = login("rs-poster@farm.com");
    MockHttpSession admin = login("rs-admin@farm.com");

    List<String> results = new ArrayList<>();
    for (int i = 0; i < ROUNDS; i++) {
      long workerId =
          MemberFixture.insert(jdbc, encoder, "rs-worker" + i + "@farm.com", "USER", "ACTIVE");
      long jobId =
          JobFixture.insert(
              jdbc,
              posterId,
              "OPEN",
              LocalDateTime.of(2031, 3, 1, 9, 0),
              List.of(LocalDate.now(clock).plusDays(3)));
      long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

      CountDownLatch start = new CountDownLatch(1);
      try (var executor = Executors.newFixedThreadPool(2)) {
        Future<String> reject =
            executor.submit(
                call(
                    post("/api/applications/{id}/reject", applicationId),
                    poster,
                    "{\"reason\":\"일정이 맞지 않습니다.\"}",
                    start));
        Future<String> suspend =
            executor.submit(
                call(
                    post("/api/admin/members/{id}/suspend", workerId),
                    admin,
                    "{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}",
                    start));
        start.countDown();
        results.add(reject.get());
        results.add(suspend.get());
      }
    }

    assertThat(results).noneMatch(r -> r.contains("CONFLICT_RETRY"));
    assertThat(results).allMatch(r -> r.startsWith("200") || r.equals("409 INVALID_STATE"));
  }

  private Callable<String> call(
      org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder,
      MockHttpSession session,
      String body,
      CountDownLatch start) {
    return () -> {
      start.await();
      var response =
          mockMvc
              .perform(
                  withToken(builder)
                      .session(session)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(body))
              .andReturn()
              .getResponse();
      String content = response.getContentAsString();
      return response.getStatus() == 200
          ? "200"
          : response.getStatus()
              + (content.contains("INVALID_STATE")
                  ? " INVALID_STATE"
                  : content.contains("CONFLICT_RETRY") ? " CONFLICT_RETRY" : " " + content);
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
