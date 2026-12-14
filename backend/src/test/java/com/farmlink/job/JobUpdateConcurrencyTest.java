package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.ImageBytes;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class JobUpdateConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int WORKERS = 99;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    emptyUploadDir();
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_file");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'race-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[JOB-01] 진행 중 지원이 없는 OPEN 공고에 title 수정 1건과 다른 작업자 지원 99건을 동시에 보내면 PENDING 공고에 APPLIED 지원이 없다")
  void updateAndApplyRace() throws Exception {
    Fixture f = fixture();
    CountDownLatch start = new CountDownLatch(1);
    List<Callable<String>> calls = new ArrayList<>();
    calls.add(() -> {
      start.await();
      var response =
          mockMvc
              .perform(
                  withToken(patch("/api/jobs/{id}", f.jobId))
                      .session(f.poster)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content("{\"title\":\"동시에 바꾼 제목\"}"))
              .andReturn()
              .getResponse();
      String code =
          response.getStatus() == 200 ? "" : JsonPath.read(response.getContentAsString(), "$.code");
      return response.getStatus() + code;
    });
    for (MockHttpSession worker : f.workers) {
      calls.add(apply(f.jobId, worker, start));
    }

    List<String> results = runAll(calls, start);

    String updateResult = results.get(0).substring(0, 3);
    List<String> applyResults = results.subList(1, results.size());
    String finalStatus = statusOf(f.jobId);
    if (updateResult.equals("200")) {
      assertThat(finalStatus).isEqualTo("PENDING");
      assertThat(applyResults).containsOnly("404");
    } else {
      assertThat(results.get(0)).isEqualTo("409INVALID_STATE");
      assertThat(applyResults).hasSize(WORKERS).containsOnly("201");
      assertThat(activeApplications(f.jobId)).isEqualTo(WORKERS);
      assertThat(finalStatus).isEqualTo("OPEN");
      assertThat(activeApplications(f.jobId)).isPositive();
    }
    assertThat(finalStatus.equals("PENDING") && activeApplications(f.jobId) > 0).isFalse();
  }

  @Test
  @DisplayName("[JOB-01] 진행 중 지원이 없는 OPEN 공고에 사진 추가 1건과 지원 99건을 동시에 보내면 PENDING 공고에 APPLIED 지원이 없다")
  void uploadAndApplyRace() throws Exception {
    Fixture f = fixture();
    CountDownLatch start = new CountDownLatch(1);
    List<Callable<String>> calls = new ArrayList<>();
    calls.add(() -> {
      start.await();
      return String.valueOf(
          mockMvc
              .perform(
                  withToken(
                          multipart("/api/jobs/{id}/files", f.jobId)
                              .file(
                                  new MockMultipartFile(
                                      "file", "a.png", "image/png", ImageBytes.PNG)))
                      .session(f.poster))
              .andReturn()
              .getResponse()
              .getStatus());
    });
    for (MockHttpSession worker : f.workers) {
      calls.add(apply(f.jobId, worker, start));
    }

    List<String> results = runAll(calls, start);

    String finalStatus = statusOf(f.jobId);
    if (finalStatus.equals("PENDING")) {
      assertThat(results.get(0)).isEqualTo("201");
      assertThat(results.subList(1, results.size())).containsOnly("404");
    } else {
      assertThat(finalStatus).isEqualTo("OPEN");
      assertThat(results.get(0)).isEqualTo("201");
      assertThat(results.subList(1, results.size())).hasSize(WORKERS).containsOnly("201");
      assertThat(activeApplications(f.jobId)).isEqualTo(WORKERS);
      assertThat(fileRows(f.jobId)).isEqualTo(1);
    }
    assertThat(finalStatus.equals("PENDING") && activeApplications(f.jobId) > 0).isFalse();
  }

  private record Fixture(long jobId, MockHttpSession poster, List<MockHttpSession> workers) {}

  private Fixture fixture() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "race-poster@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    MockHttpSession poster = login("race-poster@farm.com");
    List<MockHttpSession> workers = new ArrayList<>();
    for (int i = 0; i < WORKERS; i++) {
      String email = "race-worker%d@farm.com".formatted(i);
      MemberFixture.insert(jdbc, encoder, email, "USER", "ACTIVE");
      workers.add(login(email));
    }
    return new Fixture(jobId, poster, workers);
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

  private Callable<String> apply(long jobId, MockHttpSession worker, CountDownLatch start) {
    return () -> {
      start.await();
      return String.valueOf(
          mockMvc
              .perform(
                  withToken(post("/api/jobs/{id}/applications", jobId))
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(ApplicationFixture.applyBody(jdbc, jobId))
                      .session(worker))
              .andReturn()
              .getResponse()
              .getStatus());
    };
  }

  private String statusOf(long jobId) {
    return jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId);
  }

  private int fileRows(long jobId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_post_file WHERE job_post_id = ?", Integer.class, jobId);
  }

  private int activeApplications(long jobId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND status = 'APPLIED'",
        Integer.class,
        jobId);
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
