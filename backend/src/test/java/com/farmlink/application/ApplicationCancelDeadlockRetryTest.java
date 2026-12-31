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
import com.farmlink.support.DeadlockWatch;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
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

class ApplicationCancelDeadlockRetryTest extends SpyBeansIntegrationTestBase {

  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private long workerId;
  private long jobId;
  private long applicationId;
  private long waitingId;

  @BeforeEach
  void setUp() {
    LocalDate workDate = LocalDate.now(clock).plusDays(3);
    long posterId =
        MemberFixture.insert(jdbc, encoder, "cancel-retry-poster@farm.com", "USER", "ACTIVE");
    workerId =
        MemberFixture.insert(jdbc, encoder, "cancel-retry-worker@farm.com", "USER", "ACTIVE");
    jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    jdbc.update("UPDATE job_post SET headcount = 1 WHERE id = ?", jobId);
    JobFixture.fill(jdbc, jobId);
    long waitingWorkerId =
        MemberFixture.insert(jdbc, encoder, "cancel-retry-waiting@farm.com", "USER", "ACTIVE");
    applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, workDate);
    waitingId = ApplicationFixture.insert(jdbc, jobId, waitingWorkerId, "APPLIED");
  }

  @AfterEach
  void cleanUp() {
    DeadlockWatch.clear();
    Mockito.reset(notificationService);
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'cancel-retry-%@farm.com'");
  }

  @Test
  @DisplayName("[APP-05] 취소가 대기자의 근무를 넣은 뒤 교착이 한 번 나면 새 트랜잭션으로 다시 취소해 성공하고 대기자의 근무와 수락 인원은 하나다")
  void deadlockedCancelIsRetriedInNewTransaction() {
    failNotify(doThrow(deadlock()).doCallRealMethod());

    applicationService.cancel(applicationId, workerId, null);

    assertThat(status(applicationId)).isEqualTo("CANCELED");
    assertThat(status(waitingId)).isEqualTo("ACCEPTED");
    assertThat(schedules(applicationId)).isZero();
    assertThat(schedules(waitingId)).isEqualTo(1);
    assertThat(JobFixture.acceptedCount(jdbc, jobId)).isEqualTo(1);
    verifyBackfillNotifyCalls(2);
  }

  @Test
  @DisplayName("[APP-05] 다시 취소해도 교착이면 교착 예외로 끝나고 취소도 승계도 되지 않는다")
  void secondDeadlockFails() {
    failNotify(doThrow(deadlock()));

    assertThatThrownBy(() -> applicationService.cancel(applicationId, workerId, null))
        .isInstanceOf(DeadlockLoserDataAccessException.class);

    assertNothingChanged();
    verifyBackfillNotifyCalls(2);
  }

  @Test
  @DisplayName("[APP-05] 잠금 대기 초과는 다시 취소하지 않고 바로 실패한다")
  void lockWaitTimeoutIsNotRetried() {
    failNotify(doThrow(new CannotAcquireLockException("lock wait timeout")));

    assertThatThrownBy(() -> applicationService.cancel(applicationId, workerId, null))
        .isInstanceOf(CannotAcquireLockException.class);

    assertNothingChanged();
    verifyBackfillNotifyCalls(1);
  }

  private void assertNothingChanged() {
    assertThat(status(applicationId)).isEqualTo("ACCEPTED");
    assertThat(status(waitingId)).isEqualTo("APPLIED");
    assertThat(schedules(applicationId)).isEqualTo(1);
    assertThat(schedules(waitingId)).isZero();
    assertThat(JobFixture.acceptedCount(jdbc, jobId)).isEqualTo(1);
  }

  private void failNotify(Stubber stubber) {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> stubber.when(notificationService).notify(any(), any(), any(), any(), any()));
  }

  private void verifyBackfillNotifyCalls(int count) {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(status ->
            verify(notificationService, times(count))
                .notify(
                    any(),
                    eq(NotificationType.BACKFILL_ACCEPTED_TO_WORKER),
                    eq(jobId),
                    eq(waitingId),
                    any()));
  }

  private String status(long id) {
    return jdbc.queryForObject("SELECT status FROM job_application WHERE id = ?", String.class, id);
  }

  private int schedules(long id) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?", Integer.class, id);
  }

  private static DeadlockLoserDataAccessException deadlock() {
    return new DeadlockLoserDataAccessException("deadlock", null);
  }
}
