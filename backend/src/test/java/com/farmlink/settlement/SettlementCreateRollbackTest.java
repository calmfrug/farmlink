package com.farmlink.settlement;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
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
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class SettlementCreateRollbackTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    Mockito.reset(settlementMapper, clock);
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'rb-%@farm.com'");
  }

  @Test
  @DisplayName("[PAY-01] createFor가 예외를 던지면 마지막 날 출근 체크 전체가 롤백되어 근무는 PENDING, 지원은 ACCEPTED다")
  void failureRollsBackAttendance() throws Exception {
    doReturn(NOW).when(clock).instant();
    LocalDate today = LocalDate.now(clock);
    long posterId = MemberFixture.insert(jdbc, encoder, "rb-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "rb-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(today));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today);
    long scheduleId = WorkScheduleFixture.idOf(jdbc, applicationId, today);
    doThrow(new IllegalStateException("settlement failure"))
        .when(settlementMapper)
        .insert(any(), any(), any(), anyInt(), any(), any(), anyInt(), anyInt(), any());
    MockHttpSession poster = login("rb-poster@farm.com");

    mockMvc
        .perform(
            withToken(patch("/api/schedules/{id}/attendance", scheduleId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"attendance\":\"ATTENDED\"}"))
        .andExpect(status().isInternalServerError());

    assertThat(
            jdbc.queryForObject(
                "SELECT attendance FROM work_schedule WHERE id = ?", String.class, scheduleId))
        .isEqualTo("PENDING");
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo("ACCEPTED");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class)).isZero();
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
