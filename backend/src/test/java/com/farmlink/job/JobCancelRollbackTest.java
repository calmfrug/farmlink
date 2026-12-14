package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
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

class JobCancelRollbackTest extends SpyBeansIntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    Mockito.reset(jobMapper);
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'cancel-%@farm.com'");
  }

  @Test
  @DisplayName("[JOB-05] 지원 취소 단계(리스너)가 예외를 던지면 공고와 지원 모두 롤백된다")
  void listenerFailureRollsBackJobAndApplications() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "cancel-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "cancel-worker@farm.com", "USER", "ACTIVE");
    long worker2Id =
        MemberFixture.insert(jdbc, encoder, "cancel-worker2@farm.com", "USER", "ACTIVE");
    LocalDate workDate = LocalDate.now(clock).plusDays(5);
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    long applied = ApplicationFixture.insert(jdbc, jobId, worker2Id, "APPLIED");
    long accepted = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, accepted, workerId, workDate);
    doThrow(new IllegalStateException("listener failure"))
        .when(jobMapper)
        .addAccepted(any(), any(), anyInt());
    MockHttpSession poster = login("cancel-poster@farm.com");

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/cancel", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
        .andExpect(status().isInternalServerError());

    assertThat(jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("OPEN");
    assertThat(
            jdbc.queryForObject(
                "SELECT cancel_reason FROM job_post WHERE id = ?", String.class, jobId))
        .isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applied))
        .isEqualTo("APPLIED");
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, accepted))
        .isEqualTo("ACCEPTED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?",
                Integer.class,
                accepted))
        .isEqualTo(1);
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
