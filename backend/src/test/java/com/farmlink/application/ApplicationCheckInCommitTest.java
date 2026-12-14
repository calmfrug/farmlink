package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.application.domain.Attendance;
import com.farmlink.application.dto.CheckInRequest;
import com.farmlink.application.dto.CheckInResult;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

@ExtendWith(OutputCaptureExtension.class)
class ApplicationCheckInCommitTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long workerId;
  private long scheduleId;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    long posterId = MemberFixture.insert(jdbc, encoder, "chk-poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "chk-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(TODAY));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, TODAY);
    scheduleId = WorkScheduleFixture.idOf(jdbc, applicationId, TODAY);
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'chk-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-04] 틀린 code로 신고하면 응답이 400이고 같은 근무를 다시 읽으면 실패 횟수가 커밋돼 있다. 서버 로그에 UnexpectedRollbackException이 없다")
  void failureCountIsCommittedWithTheErrorResponse(CapturedOutput output) throws Exception {
    mockMvc
        .perform(
            withToken(post("/api/schedules/{id}/check-in", scheduleId))
                .session(login())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"654321\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("code"));

    assertThat(
            jdbc.queryForObject(
                "SELECT checkin_fail_count FROM work_schedule WHERE id = ?",
                Integer.class,
                scheduleId))
        .isEqualTo(1);
    assertThat(output.getAll()).doesNotContain("UnexpectedRollbackException");
  }

  @Test
  @DisplayName("[APP-04] 서비스에 틀린 code로 신고하면 코드 불일치 결과가 돌아오고 실패 횟수가 커밋돼 있다")
  void serviceReturnsMismatchAndCommits() {
    CheckInResult result =
        applicationService.checkIn(scheduleId, workerId, new CheckInRequest("654321"));

    assertThat(result).isInstanceOf(CheckInResult.CodeMismatch.class);
    assertThat(
            jdbc.queryForObject(
                "SELECT checkin_fail_count FROM work_schedule WHERE id = ?",
                Integer.class,
                scheduleId))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT attendance FROM work_schedule WHERE id = ?", String.class, scheduleId))
        .isEqualTo(Attendance.PENDING.name());
  }

  private MockHttpSession login() throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\"chk-worker@farm.com\",\"password\":\"%s\"}"
                            .formatted(PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
