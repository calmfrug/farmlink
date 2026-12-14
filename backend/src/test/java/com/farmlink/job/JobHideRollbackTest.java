package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import org.springframework.test.web.servlet.ResultActions;

class JobHideRollbackTest extends SpyBeansIntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    Mockito.reset(jobMapper);
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'hide-%@farm.com'");
  }

  @Test
  @DisplayName("[JOB-04] 지원 취소 단계(리스너)가 예외를 던지면 공고 상태·내린 사유·알림과 지원 모두 롤백된다")
  void listenerFailureRollsBackHide() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "hide-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "hide-worker@farm.com", "USER", "ACTIVE");
    long worker2Id = MemberFixture.insert(jdbc, encoder, "hide-worker2@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "hide-admin@farm.com", "ADMIN", "ACTIVE");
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

    hide(jobId).andExpect(status().isInternalServerError());

    assertThat(
            jdbc.queryForMap(
                "SELECT status, hidden_reason, hidden_by, hidden_at FROM job_post WHERE id = ?",
                jobId))
        .containsEntry("status", "OPEN")
        .containsEntry("hidden_reason", null)
        .containsEntry("hidden_by", null)
        .containsEntry("hidden_at", null);
    assertThat(statusOf("job_application", applied)).isEqualTo("APPLIED");
    assertThat(statusOf("job_application", accepted)).isEqualTo("ACCEPTED");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Integer.class)).isZero();
  }

  @Test
  @DisplayName(
      "[JOB-04] (E-21) ACCEPTED 지원에 DISPUTED 근무가 있으면 내리기는 409 INVALID_STATE이고 공고와 지원이 바뀌지 않는다")
  void disputedScheduleBlocksHide() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "hide-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "hide-worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "hide-admin@farm.com", "ADMIN", "ACTIVE");
    LocalDate today = LocalDate.now(clock);
    long jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(today));
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.disputed(jdbc, applicationId, workerId, posterId, today);

    hide(jobId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(statusOf("job_post", jobId)).isEqualTo("OPEN");
    assertThat(statusOf("job_application", applicationId)).isEqualTo("ACCEPTED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(1);
  }

  private ResultActions hide(long jobId) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/jobs/{id}/hide", jobId))
            .session(login("hide-admin@farm.com"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"부적절한 내용입니다.\"}"));
  }

  private String statusOf(String table, long id) {
    return jdbc.queryForObject("SELECT status FROM " + table + " WHERE id = ?", String.class, id);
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
