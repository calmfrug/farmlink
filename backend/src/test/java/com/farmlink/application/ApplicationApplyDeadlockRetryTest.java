package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.farmlink.application.dto.ApplyRequest;
import com.farmlink.notification.domain.NotificationType;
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

class ApplicationApplyDeadlockRetryTest extends SpyBeansIntegrationTestBase {

  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private LocalDate workDate;
  private long workerId;
  private long jobId;

  @BeforeEach
  void setUp() {
    workDate = LocalDate.now(clock).plusDays(3);
    long posterId =
        MemberFixture.insert(jdbc, encoder, "apply-retry-poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "apply-retry-worker@farm.com", "USER", "ACTIVE");
    jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
  }

  @AfterEach
  void cleanUp() {
    Mockito.reset(notificationService);
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'apply-retry-%@farm.com'");
  }

  @Test
  @DisplayName("[APP-01] 지원 행을 넣은 뒤 교착이 한 번 나면 새 트랜잭션으로 다시 지원해 성공하고 지원 행은 하나다")
  void deadlockedApplyIsRetriedInNewTransaction() {
    failNotify(doThrow(deadlock()).doCallRealMethod());

    applicationService.apply(jobId, workerId, new ApplyRequest(List.of(workDate)));

    assertThat(applications()).isEqualTo(1);
    verifyNotifyCalls(2);
  }

  @Test
  @DisplayName("[APP-01] 다시 지원해도 교착이면 교착 예외로 끝나고 지원 행이 없다")
  void secondDeadlockFails() {
    failNotify(doThrow(deadlock()));

    assertThatThrownBy(
            () -> applicationService.apply(jobId, workerId, new ApplyRequest(List.of(workDate))))
        .isInstanceOf(DeadlockLoserDataAccessException.class);

    assertThat(applications()).isZero();
    verifyNotifyCalls(2);
  }

  @Test
  @DisplayName("[APP-01] 잠금 대기 초과는 다시 지원하지 않고 바로 실패한다")
  void lockWaitTimeoutIsNotRetried() {
    failNotify(doThrow(new CannotAcquireLockException("lock wait timeout")));

    assertThatThrownBy(
            () -> applicationService.apply(jobId, workerId, new ApplyRequest(List.of(workDate))))
        .isInstanceOf(CannotAcquireLockException.class);

    assertThat(applications()).isZero();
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
                .notify(any(), eq(NotificationType.APPLICATION_RECEIVED), eq(jobId), any(), any()));
  }

  private int applications() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND applicant_id = ?",
        Integer.class,
        jobId,
        workerId);
  }

  private static DeadlockLoserDataAccessException deadlock() {
    return new DeadlockLoserDataAccessException("deadlock", null);
  }
}
