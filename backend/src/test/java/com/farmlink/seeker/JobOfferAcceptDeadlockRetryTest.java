package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.farmlink.notification.domain.NotificationType;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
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

class JobOfferAcceptDeadlockRetryTest extends SpyBeansIntegrationTestBase {

  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private LocalDate workDate;
  private long workerId;
  private long jobId;
  private long offerId;

  @BeforeEach
  void setUp() {
    workDate = LocalDate.now(clock).plusDays(3);
    long posterId =
        MemberFixture.insert(jdbc, encoder, "offer-retry-poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "offer-retry-worker@farm.com", "USER", "ACTIVE");
    jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    offerId = JobOfferFixture.insert(jdbc, jobId, null, posterId, workerId, "OFFERED");
  }

  @AfterEach
  void cleanUp() {
    Mockito.reset(notificationService);
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_offer_date");
    jdbc.update("DELETE FROM job_offer");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'offer-retry-%@farm.com'");
  }

  @Test
  @DisplayName("[SEK-04] 지원 행을 넣은 뒤 교착이 한 번 나면 새 트랜잭션으로 다시 수락해 성공하고 지원·근무·수락 인원은 하나다")
  void deadlockedAcceptIsRetriedInNewTransaction() {
    failNotify(doThrow(deadlock()).doCallRealMethod());

    jobOfferService.accept(offerId, workerId);

    assertThat(applications()).isEqualTo(1);
    assertThat(count("SELECT COUNT(*) FROM work_schedule WHERE worker_id = ?", workerId))
        .isEqualTo(1);
    assertThat(count("SELECT accepted_count FROM job_post_date WHERE job_post_id = ?", jobId))
        .isEqualTo(1);
    assertThat(offerStatus()).isEqualTo("ACCEPTED");
    verifyNotifyCalls(2);
  }

  @Test
  @DisplayName("[SEK-04] 다시 수락해도 교착이면 교착 예외로 끝나고 지원 행이 없으며 제안은 OFFERED다")
  void secondDeadlockFails() {
    failNotify(doThrow(deadlock()));

    assertThatThrownBy(() -> jobOfferService.accept(offerId, workerId))
        .isInstanceOf(DeadlockLoserDataAccessException.class);

    assertThat(applications()).isZero();
    assertThat(offerStatus()).isEqualTo("OFFERED");
    verifyNotifyCalls(2);
  }

  @Test
  @DisplayName("[SEK-04] 잠금 대기 초과는 다시 수락하지 않고 바로 실패한다")
  void lockWaitTimeoutIsNotRetried() {
    failNotify(doThrow(new CannotAcquireLockException("lock wait timeout")));

    assertThatThrownBy(() -> jobOfferService.accept(offerId, workerId))
        .isInstanceOf(CannotAcquireLockException.class);

    assertThat(applications()).isZero();
    assertThat(offerStatus()).isEqualTo("OFFERED");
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
                .notify(any(), eq(NotificationType.OFFER_ACCEPTED), eq(jobId), any(), any()));
  }

  private int applications() {
    return count("SELECT COUNT(*) FROM job_application WHERE job_post_id = ?", jobId);
  }

  private int count(String sql, long id) {
    return jdbc.queryForObject(sql, Integer.class, id);
  }

  private String offerStatus() {
    return jdbc.queryForObject("SELECT status FROM job_offer WHERE id = ?", String.class, offerId);
  }

  private static DeadlockLoserDataAccessException deadlock() {
    return new DeadlockLoserDataAccessException("deadlock", null);
  }
}
