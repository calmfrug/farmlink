package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.farmlink.notification.domain.NotificationType;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.stubbing.Stubber;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationAcceptDeadlockRetryTest extends SpyBeansIntegrationTestBase {

  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private LocalDate workDate;
  private long posterId;
  private long jobId;
  private long applicationId;

  @BeforeEach
  void setUp() {
    workDate = LocalDate.now(clock).plusDays(3);
    posterId =
        MemberFixture.insert(jdbc, encoder, "accept-retry-poster@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, encoder, "accept-retry-worker@farm.com", "USER", "ACTIVE");
    jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
  }

  @AfterEach
  void cleanUp() {
    Mockito.reset(notificationService);
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'accept-retry-%@farm.com'");
  }

  @Test
  @DisplayName("[APP-02] 근무를 넣은 뒤 교착이 한 번 나면 새 트랜잭션으로 다시 수락해 성공하고 근무와 수락 인원은 하나다")
  void deadlockedAcceptIsRetriedInNewTransaction() {
    failNotify(doThrow(deadlock()).doCallRealMethod());

    applicationService.accept(applicationId, posterId);

    assertThat(applicationStatus()).isEqualTo("ACCEPTED");
    assertThat(schedules()).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT accepted_count FROM job_post_date WHERE job_post_id = ?",
                Integer.class,
                jobId))
        .isEqualTo(1);
    verifyNotifyCalls(2);
  }

  @Test
  @DisplayName("[APP-02] 다시 수락해도 교착이면 교착 예외로 끝나고 지원은 APPLIED이며 근무가 없다")
  void secondDeadlockFails() {
    failNotify(doThrow(deadlock()));

    assertThatThrownBy(() -> applicationService.accept(applicationId, posterId))
        .isInstanceOf(DeadlockLoserDataAccessException.class);

    assertThat(applicationStatus()).isEqualTo("APPLIED");
    assertThat(schedules()).isZero();
    verifyNotifyCalls(2);
  }

  @Test
  @DisplayName("[APP-02] 잠금 대기 초과는 다시 수락하지 않고 바로 실패한다")
  void lockWaitTimeoutIsNotRetried() {
    failNotify(doThrow(new CannotAcquireLockException("lock wait timeout")));

    assertThatThrownBy(() -> applicationService.accept(applicationId, posterId))
        .isInstanceOf(CannotAcquireLockException.class);

    assertThat(applicationStatus()).isEqualTo("APPLIED");
    assertThat(schedules()).isZero();
    verifyNotifyCalls(1);
  }

  private void failNotify(Stubber stubber) {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> stubber.when(notificationService).notify(any(), any(), any(), any(), any()));
  }

  private void verifyNotifyCalls(int count) {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(status ->
            verify(notificationService, times(count))
                .notify(any(), eq(NotificationType.APPLICATION_ACCEPTED), eq(jobId), any(), any()));
  }

  private String applicationStatus() {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private int schedules() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?",
        Integer.class,
        applicationId);
  }

  private static DeadlockLoserDataAccessException deadlock() {
    return new DeadlockLoserDataAccessException("deadlock", null);
  }
}
