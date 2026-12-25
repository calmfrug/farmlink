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
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class ApplicationCheckInConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int ROUNDS = 30;
  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private MockHttpSession poster;
  private MockHttpSession worker;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "ci-poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "ci-worker@farm.com", "USER", "ACTIVE");
    poster = login("ci-poster@farm.com");
    worker = login("ci-worker@farm.com");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'ci-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-04] 오늘 PENDING 근무에 작업자의 SELF 신고와 구인자의 NO_SHOW 체크를 동시에 보내면(반복) 교착 없이 NO_SHOW는 항상 200이고 신고는 200 또는 409이며 근무는 NO_SHOW다")
  void selfCheckInVersusNoShow() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      long scheduleId = newSchedule();

      Result[] results = race(scheduleId, "{}");
      int[] statuses = {results[0].status(), results[1].status()};

      assertThat(statuses[1]).as("NO_SHOW round %d", round).isEqualTo(200);
      assertThat(statuses[0]).as("check-in round %d", round).isIn(200, 409);
      if (statuses[0] == 409) {
        assertThat(results[0].code())
            .as("check-in code round %d", round)
            .isEqualTo("INVALID_STATE");
      }
      assertThat(attendanceOf(scheduleId)).isEqualTo("NO_SHOW");
      assertThat(checkinTypeOf(scheduleId)).isEqualTo(statuses[0] == 200 ? "SELF" : null);
      removeSchedule(scheduleId);
    }
  }

  @Test
  @DisplayName(
      "[APP-04] 오늘 PENDING 근무에 작업자의 CODE 신고와 구인자의 NO_SHOW 체크를 동시에 보내면(반복) 교착 없이 신고 200과 NO_SHOW 409(근무 PENDING), 또는 NO_SHOW 200과 신고 409(근무 NO_SHOW) 중 하나다")
  void codeCheckInVersusNoShow() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      long scheduleId = newSchedule();

      Result[] results = race(scheduleId, "{\"code\":\"" + WorkScheduleFixture.CODE + "\"}");
      int[] statuses = {results[0].status(), results[1].status()};

      if (statuses[0] == 200) {
        assertThat(statuses[1]).as("round %d", round).isEqualTo(409);
        assertThat(results[1].code()).as("NO_SHOW code round %d", round).isEqualTo("INVALID_STATE");
        assertThat(attendanceOf(scheduleId)).isEqualTo("PENDING");
        assertThat(checkinTypeOf(scheduleId)).isEqualTo("CODE");
      } else {
        assertThat(statuses).as("round %d", round).containsExactly(409, 200);
        assertThat(results[0].code())
            .as("check-in code round %d", round)
            .isEqualTo("INVALID_STATE");
        assertThat(attendanceOf(scheduleId)).isEqualTo("NO_SHOW");
        assertThat(checkinTypeOf(scheduleId)).isNull();
      }
      removeSchedule(scheduleId);
    }
  }

  @Test
  @DisplayName(
      "[APP-01] (E-16) 오늘 PENDING 근무에 작업자의 SELF 신고와 구인자의 지원 취소를 동시에 보내면(반복) 신고 200과 취소 409 ATTENDANCE_UNCHECKED(지원 ACCEPTED, 근무 유지), 또는 취소 200과 신고 실패(지원 CANCELED) 중 하나다")
  void selfCheckInVersusPosterCancel() throws Exception {
    for (int round = 0; round < ROUNDS; round++) {
      long scheduleId = newSchedule();
      long applicationId =
          jdbc.queryForObject(
              "SELECT application_id FROM work_schedule WHERE id = ?", Long.class, scheduleId);

      Result[] results =
          race(
              scheduleId,
              "{}",
              withToken(post("/api/applications/{id}/cancel", applicationId)).session(poster));

      String status =
          jdbc.queryForObject(
              "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
      if (results[0].status() == 200) {
        assertThat(results[1])
            .as("round %d", round)
            .isEqualTo(new Result(409, "ATTENDANCE_UNCHECKED"));
        assertThat(status).isEqualTo("ACCEPTED");
        assertThat(checkinTypeOf(scheduleId)).isEqualTo("SELF");
      } else {
        assertThat(results[1].status()).as("round %d", round).isEqualTo(200);
        assertThat(results[0].status()).as("round %d", round).isIn(404, 409);
        assertThat(status).isEqualTo("CANCELED");
      }
      removeSchedule(scheduleId);
    }
  }

  private Result[] race(long scheduleId, String checkInBody) throws Exception {
    return race(
        scheduleId,
        checkInBody,
        withToken(patch("/api/schedules/{id}/attendance", scheduleId))
            .session(poster)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"attendance\":\"NO_SHOW\"}"));
  }

  private Result[] race(
      long scheduleId, String checkInBody, MockHttpServletRequestBuilder posterRequest)
      throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<Result> checkIn =
          executor.submit(
              request(
                  start,
                  withToken(post("/api/schedules/{id}/check-in", scheduleId))
                      .session(worker)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(checkInBody)));
      Future<Result> byPoster = executor.submit(request(start, posterRequest));
      start.countDown();
      return new Result[] {checkIn.get(), byPoster.get()};
    }
  }

  private Callable<Result> request(CountDownLatch start, MockHttpServletRequestBuilder builder) {
    return () -> {
      start.await();
      MockHttpServletResponse response = mockMvc.perform(builder).andReturn().getResponse();
      String body = response.getContentAsString();
      String code = response.getStatus() == 200 ? null : JsonPath.read(body, "$.code");
      return new Result(response.getStatus(), code);
    };
  }

  private record Result(int status, String code) {}

  private long newSchedule() {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(TODAY));
    JobFixture.setAcceptedCount(jdbc, jobId, 1);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, TODAY);
    return WorkScheduleFixture.idOf(jdbc, applicationId, TODAY);
  }

  private void removeSchedule(long scheduleId) {
    jdbc.update("DELETE FROM work_schedule WHERE id = ?", scheduleId);
  }

  private String attendanceOf(long scheduleId) {
    return jdbc.queryForObject(
        "SELECT attendance FROM work_schedule WHERE id = ?", String.class, scheduleId);
  }

  private String checkinTypeOf(long scheduleId) {
    return jdbc.queryForObject(
        "SELECT checkin_type FROM work_schedule WHERE id = ?", String.class, scheduleId);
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
