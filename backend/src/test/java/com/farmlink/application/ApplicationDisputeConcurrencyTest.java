package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class ApplicationDisputeConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int REQUESTS = 20;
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
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'dsp-%@farm.com'");
  }

  @Test
  @DisplayName("[APP-04] 같은 근무에 이의 20건을 동시에 보내면 1건만 200이고 나머지는 409 INVALID_STATE이며 이의 행은 1건이다")
  void sameScheduleDisputedOnce() throws Exception {
    LocalDate today = LocalDate.now(clock);
    long posterId = MemberFixture.insert(jdbc, encoder, "dsp-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "dsp-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(today));
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.reportedNoShow(jdbc, applicationId, workerId, today, "SELF");
    long scheduleId = WorkScheduleFixture.idOf(jdbc, applicationId, today);
    MockHttpSession worker = login("dsp-worker@farm.com");

    CountDownLatch start = new CountDownLatch(1);
    List<String> outcomes = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(REQUESTS)) {
      List<Future<String>> futures = new ArrayList<>();
      for (int i = 0; i < REQUESTS; i++) {
        futures.add(executor.submit(dispute(scheduleId, worker, start)));
      }
      start.countDown();
      for (var future : futures) {
        outcomes.add(future.get());
      }
    }

    assertThat(outcomes.stream().filter(o -> o.equals("200")).count()).isEqualTo(1);
    assertThat(outcomes.stream().filter(o -> o.equals("409 INVALID_STATE")).count())
        .isEqualTo(REQUESTS - 1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM attendance_dispute WHERE schedule_id = ?",
                Integer.class,
                scheduleId))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT attendance FROM work_schedule WHERE id = ?", String.class, scheduleId))
        .isEqualTo("DISPUTED");
  }

  private Callable<String> dispute(long scheduleId, MockHttpSession session, CountDownLatch start) {
    return () -> {
      start.await();
      MockHttpServletResponse response =
          mockMvc
              .perform(
                  withToken(post("/api/schedules/{id}/dispute", scheduleId))
                      .session(session)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content("{\"reason\":\"출근을 신고했습니다.\"}"))
              .andReturn()
              .getResponse();
      if (response.getStatus() == 200) {
        return "200";
      }
      String body = response.getContentAsString();
      return body.contains("INVALID_STATE")
          ? response.getStatus() + " INVALID_STATE"
          : response.getStatus() + " " + body;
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
