package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class ApplicationAttendanceConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int PER_SIDE = 50;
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
    jdbc.update("DELETE FROM member WHERE email LIKE 'att-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-04] 근무 D-1(PENDING)과 D+1(PENDING)인 ACCEPTED 지원에 D-1 ATTENDED 체크 50건과 작업자 지원 취소 50건을 동시에 보내면 체크 성공 1이고, 취소는 체크가 끝나기 전에는 ATTENDANCE_AWAITING_POSTER, 끝난 뒤에는 많아야 1건만 성공하며 D-1은 ATTENDED(POSTER)다")
  void checkVersusCancel() throws Exception {
    LocalDate today = LocalDate.now(clock);
    long posterId = MemberFixture.insert(jdbc, encoder, "att-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "att-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(today.minusDays(1), today.plusDays(1)));
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today.minusDays(1));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today.plusDays(1));
    long scheduleId = WorkScheduleFixture.idOf(jdbc, applicationId, today.minusDays(1));
    MockHttpSession poster = login("att-poster@farm.com");
    MockHttpSession worker = login("att-worker@farm.com");

    CountDownLatch start = new CountDownLatch(1);
    List<String> checks = new ArrayList<>();
    List<String> cancels = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(PER_SIDE * 2)) {
      List<Future<String>> checkFutures = new ArrayList<>();
      List<Future<String>> cancelFutures = new ArrayList<>();
      for (int i = 0; i < PER_SIDE; i++) {
        checkFutures.add(executor.submit(check(scheduleId, poster, start)));
        cancelFutures.add(executor.submit(cancel(applicationId, worker, start)));
      }
      start.countDown();
      for (var f : checkFutures) checks.add(f.get());
      for (var f : cancelFutures) cancels.add(f.get());
    }

    assertThat(checks.stream().filter(r -> r.equals("200")).count()).isEqualTo(1);
    assertThat(checks.stream().filter(r -> !r.equals("200"))).containsOnly("409 INVALID_STATE");
    long cancelSucceeded = cancels.stream().filter(r -> r.equals("200")).count();
    assertThat(cancelSucceeded).isBetween(0L, 1L);
    assertThat(cancels.stream().filter(r -> !r.equals("200")))
        .isSubsetOf(
            cancelSucceeded == 1
                ? List.of("409 ATTENDANCE_AWAITING_POSTER", "409 INVALID_STATE")
                : List.of("409 ATTENDANCE_AWAITING_POSTER"));
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo(cancelSucceeded == 1 ? "CANCELED" : "ACCEPTED");
    assertThat(
            jdbc.queryForMap(
                "SELECT attendance, checked_by FROM work_schedule WHERE id = ?", scheduleId))
        .containsEntry("attendance", "ATTENDED")
        .containsEntry("checked_by", "POSTER");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(cancelSucceeded == 1 ? 1 : 2);
  }

  private Callable<String> check(long scheduleId, MockHttpSession session, CountDownLatch start) {
    return () -> {
      start.await();
      return outcome(
          mockMvc
              .perform(
                  withToken(patch("/api/schedules/{id}/attendance", scheduleId))
                      .session(session)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content("{\"attendance\":\"ATTENDED\"}"))
              .andReturn()
              .getResponse());
    };
  }

  private Callable<String> cancel(
      long applicationId, MockHttpSession session, CountDownLatch start) {
    return () -> {
      start.await();
      return outcome(
          mockMvc
              .perform(
                  withToken(post("/api/applications/{id}/cancel", applicationId)).session(session))
              .andReturn()
              .getResponse());
    };
  }

  private static String outcome(org.springframework.mock.web.MockHttpServletResponse response)
      throws Exception {
    if (response.getStatus() == 200) {
      return "200";
    }
    String body = response.getContentAsString();
    for (String code : List.of("INVALID_STATE", "ATTENDANCE_AWAITING_POSTER")) {
      if (body.contains(code)) {
        return response.getStatus() + " " + code;
      }
    }
    return response.getStatus() + " " + body;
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
