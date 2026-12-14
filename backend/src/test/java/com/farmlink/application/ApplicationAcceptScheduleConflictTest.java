package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class ApplicationAcceptScheduleConflictTest extends SpyBeansIntegrationTestBase {

  private static final int JOBS = 100;
  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @BeforeEach
  void fixClock() {
    doReturn(NOW).when(clock).instant();
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'conflict-%@farm.com'");
  }

  @Test
  @DisplayName("[APP-03] 작업일 3개 중 마지막 하루만 겹치면 409 SCHEDULE_CONFLICT이고 앞 두 날짜 행도 남지 않는다")
  void conflictOnLastDateLeavesNoRows() throws Exception {
    LocalDate today = LocalDate.now(clock);
    long posterId = member("conflict-poster@farm.com");
    long workerId = member("conflict-worker@farm.com");
    long existingJob = job(posterId, 3, List.of(today.plusDays(9)));
    long existing = ApplicationFixture.insert(jdbc, existingJob, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, existing, workerId, today.plusDays(9));
    long jobId = job(posterId, 3, List.of(today.plusDays(3), today.plusDays(4), today.plusDays(9)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    acceptAs("conflict-poster@farm.com", applicationId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));

    assertThat(count("SELECT COUNT(*) FROM work_schedule WHERE application_id = ?", applicationId))
        .isZero();
    assertThat(count("SELECT COUNT(*) FROM work_schedule")).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo("APPLIED");
    assertThat(count("SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?", jobId))
        .isZero();
  }

  @RepeatedTest(value = 20, name = "{displayName} {currentRepetition}/{totalRepetitions}")
  @DisplayName(
      "[APP-03] 날짜가 하루 겹치는 공고 A, B의 같은 작업자 지원을 동시에 수락하면 성공 1, SCHEDULE_CONFLICT 1이고 수락 인원 합은 성공한 공고의 작업일 수, work_schedule은 성공한 공고 작업일 수와 같다")
  void twoJobsRace() throws Exception {
    LocalDate today = LocalDate.now(clock);
    long workerId = member("conflict-worker@farm.com");
    long posterA = member("conflict-a@farm.com");
    long posterB = member("conflict-b@farm.com");
    long jobA = job(posterA, 3, List.of(today.plusDays(3), today.plusDays(4)));
    long jobB = job(posterB, 3, List.of(today.plusDays(4), today.plusDays(5), today.plusDays(6)));
    long appA = ApplicationFixture.insert(jdbc, jobA, workerId, "APPLIED");
    long appB = ApplicationFixture.insert(jdbc, jobB, workerId, "APPLIED");
    MockHttpSession sessionA = login("conflict-a@farm.com");
    MockHttpSession sessionB = login("conflict-b@farm.com");

    CountDownLatch start = new CountDownLatch(1);
    List<String> results = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> a = executor.submit(call(appA, sessionA, start));
      Future<String> b = executor.submit(call(appB, sessionB, start));
      start.countDown();
      results.add(a.get());
      results.add(b.get());
    }

    assertThat(results).containsExactlyInAnyOrder("200", "409 SCHEDULE_CONFLICT");
    int expectedRows = results.get(0).equals("200") ? 2 : 3;
    assertThat(count("SELECT SUM(accepted_count) FROM job_post_date")).isEqualTo(expectedRows);
    assertThat(count("SELECT COUNT(*) FROM work_schedule")).isEqualTo(expectedRows);
    assertThat(count("SELECT COUNT(DISTINCT worker_id) FROM work_schedule")).isEqualTo(1);
    assertThat(applicationCount(workerId, "ACCEPTED")).isEqualTo(1);
    assertThat(applicationCount(workerId, "APPLIED")).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[APP-03] 서로 다른 구인자의 공고 100개(모두 D+5 포함)에 대한 같은 작업자의 지원 100건을 동시에 수락하면 성공 1, SCHEDULE_CONFLICT 99, D+5 근무 1행, accepted_count 합 1이다")
  void hundredJobsRace() throws Exception {
    LocalDate today = LocalDate.now(clock);
    long workerId = member("conflict-worker@farm.com");
    List<Long> applicationIds = new ArrayList<>();
    List<MockHttpSession> sessions = new ArrayList<>();
    for (int i = 0; i < JOBS; i++) {
      String email = "conflict-p" + i + "@farm.com";
      long posterId = member(email);
      long jobId = job(posterId, 3, List.of(today.plusDays(5)));
      applicationIds.add(ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED"));
      sessions.add(login(email));
    }

    CountDownLatch start = new CountDownLatch(1);
    List<String> results = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(JOBS)) {
      List<Future<String>> futures = new ArrayList<>();
      for (int i = 0; i < JOBS; i++) {
        futures.add(executor.submit(call(applicationIds.get(i), sessions.get(i), start)));
      }
      start.countDown();
      for (var f : futures) results.add(f.get());
    }

    assertThat(results.stream().filter(r -> r.equals("200")).count()).isEqualTo(1);
    assertThat(results.stream().filter(r -> r.equals("409 SCHEDULE_CONFLICT")).count())
        .isEqualTo(JOBS - 1);
    assertThat(
            count(
                "SELECT COUNT(*) FROM work_schedule WHERE worker_id = ? AND work_date = ?",
                workerId,
                today.plusDays(5)))
        .isEqualTo(1);
    assertThat(count("SELECT SUM(accepted_count) FROM job_post_date")).isEqualTo(1);
    assertThat(applicationCount(workerId, "ACCEPTED")).isEqualTo(1);
    assertThat(applicationCount(workerId, "APPLIED")).isEqualTo(JOBS - 1);
  }

  private long member(String email) {
    return MemberFixture.insert(jdbc, encoder, email, "USER", "ACTIVE");
  }

  private long job(long posterId, int headcount, List<LocalDate> dates) {
    long jobId =
        JobFixture.insert(jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), dates);
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, jobId);
    return jobId;
  }

  private int applicationCount(long workerId, String status) {
    return count(
        "SELECT COUNT(*) FROM job_application WHERE applicant_id = ? AND status = ?",
        workerId,
        status);
  }

  private int count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Integer.class, args);
  }

  private org.springframework.test.web.servlet.ResultActions acceptAs(
      String email, long applicationId) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/applications/{id}/accept", applicationId)).session(login(email)));
  }

  private Callable<String> call(long applicationId, MockHttpSession session, CountDownLatch start) {
    return () -> {
      start.await();
      var response =
          mockMvc
              .perform(
                  withToken(post("/api/applications/{id}/accept", applicationId)).session(session))
              .andReturn()
              .getResponse();
      if (response.getStatus() == 200) {
        return "200";
      }
      String body = response.getContentAsString();
      return response.getStatus()
          + " "
          + (body.contains("SCHEDULE_CONFLICT") ? "SCHEDULE_CONFLICT" : body);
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
