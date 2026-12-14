package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationNotifyRollbackTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  @AfterEach
  void cleanUp() {
    Mockito.reset(notificationService, clock);
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'notify-rollback-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[NOT-02] NotificationService#notify가 예외를 던지면 수락은 롤백되어 지원은 APPLIED 그대로이고 work_schedule이 생기지 않는다")
  void acceptRollsBackWhenNotifyFails() {
    doReturn(NOW).when(clock).instant();
    long posterId =
        MemberFixture.insert(jdbc, encoder, "notify-rollback-poster@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, encoder, "notify-rollback-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(status ->
            doThrow(new IllegalStateException("notify failed"))
                .when(notificationService)
                .notify(any(), any(), any(), any(), any()));

    assertThatThrownBy(() -> applicationService.accept(applicationId, posterId))
        .isInstanceOf(IllegalStateException.class);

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
    assertThat(
            jdbc.queryForObject(
                "SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?",
                Integer.class,
                jobId))
        .isZero();
  }
}
