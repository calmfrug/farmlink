package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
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

class JobDeleteConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int WORKERS = 99;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_file");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'drace-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[JOB-01] (E-13) 지원 이력이 없는 OPEN 공고에 삭제 1건과 다른 작업자 지원 99건을 동시에 보내면 어느 쪽이든 500이 없고 결과가 일관된다")
  void deleteAndApplyRace() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "drace-poster@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    MockHttpSession poster = login("drace-poster@farm.com");
    List<MockHttpSession> workers = new ArrayList<>();
    for (int i = 0; i < WORKERS; i++) {
      String email = "drace-worker%d@farm.com".formatted(i);
      MemberFixture.insert(jdbc, encoder, email, "USER", "ACTIVE");
      workers.add(login(email));
    }
    String applyBody = ApplicationFixture.applyBody(jdbc, jobId);
    CountDownLatch start = new CountDownLatch(1);
    List<Callable<String>> calls = new ArrayList<>();
    calls.add(() -> {
      start.await();
      var response =
          mockMvc
              .perform(withToken(delete("/api/jobs/{id}", jobId)).session(poster))
              .andReturn()
              .getResponse();
      String code =
          response.getStatus() == 204 ? "" : JsonPath.read(response.getContentAsString(), "$.code");
      return response.getStatus() + code;
    });
    for (MockHttpSession worker : workers) {
      calls.add(() -> {
        start.await();
        return String.valueOf(
            mockMvc
                .perform(
                    withToken(post("/api/jobs/{id}/applications", jobId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(applyBody)
                        .session(worker))
                .andReturn()
                .getResponse()
                .getStatus());
      });
    }

    List<String> results = runAll(calls, start);

    List<String> applyResults = results.subList(1, results.size());
    assertThat(results).noneMatch(r -> r.startsWith("5"));
    if (results.get(0).equals("204")) {
      assertThat(applyResults).containsOnly("404");
      assertThat(jobRows(jobId)).isZero();
    } else {
      assertThat(results.get(0)).isEqualTo("409INVALID_STATE");
      assertThat(applyResults).hasSize(WORKERS).containsOnly("201");
      assertThat(jobRows(jobId)).isEqualTo(1);
    }
  }

  @Test
  @DisplayName(
      "[JOB-01] (E-13) 지원 이력이 없는 OPEN 공고에 삭제와 상세 조회를 동시에 보내면 상세는 200(작업일 1개 이상) 또는 404 NOT_FOUND이고 500이 없다")
  void deleteAndDetailRace() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "drace-poster@farm.com", "USER", "ACTIVE");
    MockHttpSession poster = login("drace-poster@farm.com");
    for (int round = 0; round < 40; round++) {
      long jobId =
          JobFixture.insert(
              jdbc,
              posterId,
              "OPEN",
              LocalDateTime.of(2031, 3, 1, 9, 0),
              List.of(LocalDate.now(clock).plusDays(3)));
      CountDownLatch start = new CountDownLatch(1);
      List<Callable<String>> calls = new ArrayList<>();
      calls.add(() -> {
        start.await();
        return "D"
            + mockMvc
                .perform(withToken(delete("/api/jobs/{id}", jobId)).session(poster))
                .andReturn()
                .getResponse()
                .getStatus();
      });
      for (int i = 0; i < 30; i++) {
        calls.add(() -> {
          start.await();
          var response =
              mockMvc
                  .perform(get("/api/jobs/{id}", jobId).session(poster))
                  .andReturn()
                  .getResponse();
          if (response.getStatus() != 200) {
            return "G" + response.getStatus();
          }
          List<Object> dates = JsonPath.read(response.getContentAsString(), "$.workDates");
          return dates.isEmpty() ? "G200-empty" : "G200";
        });
      }

      List<String> results = runAll(calls, start);

      assertThat(results.get(0)).isEqualTo("D204");
      assertThat(results.subList(1, results.size())).isSubsetOf("G200", "G404");
    }
  }

  private List<String> runAll(List<Callable<String>> calls, CountDownLatch start) throws Exception {
    List<String> results = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(calls.size())) {
      List<Future<String>> futures = new ArrayList<>();
      for (var call : calls) {
        futures.add(executor.submit(call));
      }
      start.countDown();
      for (var future : futures) {
        results.add(future.get());
      }
    }
    return results;
  }

  private int jobRows(long jobId) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM job_post WHERE id = ?", Integer.class, jobId);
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
