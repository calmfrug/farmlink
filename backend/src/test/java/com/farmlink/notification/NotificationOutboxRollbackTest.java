package com.farmlink.notification;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;

class NotificationOutboxRollbackTest extends SpyBeansIntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    Mockito.reset(spiedNotificationService());
    jdbc.update("DELETE FROM notification_outbox");
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'outbox-rollback-%@farm.com'");
  }

  @Test
  @DisplayName("[NOT-04] 알림과 outbox가 저장된 뒤 사건이 실패해 롤백되는 요청이면 알림과 outbox가 모두 없다")
  void rolledBackRequestLeavesNeitherNotificationNorOutbox() throws Exception {
    long posterId =
        MemberFixture.insert(jdbc, encoder, "outbox-rollback-poster@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, encoder, "outbox-rollback-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    jdbc.update("UPDATE job_post SET headcount = 1 WHERE id = ?", jobId);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    MockHttpSession poster = login("outbox-rollback-poster@farm.com");
    AtomicInteger notificationsBeforeFailure = new AtomicInteger(-1);
    AtomicInteger outboxBeforeFailure = new AtomicInteger(-1);
    doAnswer(
            invocation -> {
              invocation.callRealMethod();
              notificationsBeforeFailure.set(
                  jdbc.queryForObject(
                      "SELECT COUNT(*) FROM notification WHERE member_id = ?",
                      Integer.class,
                      workerId));
              outboxBeforeFailure.set(
                  jdbc.queryForObject(
                      "SELECT COUNT(*) FROM notification_outbox WHERE member_id = ?",
                      Integer.class,
                      workerId));
              throw new IllegalStateException("알림 저장 뒤 사건 실패");
            })
        .when(spiedNotificationService())
        .notify(any(), any(), any(), any(), any());

    mockMvc
        .perform(withToken(post("/api/applications/{id}/accept", applicationId)).session(poster))
        .andExpect(status().isInternalServerError());

    assertThat(notificationsBeforeFailure.get()).isEqualTo(1);
    assertThat(outboxBeforeFailure.get()).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo("APPLIED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Integer.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox", Integer.class))
        .isZero();
  }

  private NotificationService spiedNotificationService() {
    return AopTestUtils.getUltimateTargetObject(notificationService);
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
