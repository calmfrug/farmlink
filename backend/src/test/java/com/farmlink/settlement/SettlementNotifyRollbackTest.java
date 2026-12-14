package com.farmlink.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import com.farmlink.settlement.service.SettlementService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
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

class SettlementNotifyRollbackTest extends SpyBeansIntegrationTestBase {

  @Autowired SettlementService settlementService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  @AfterEach
  void cleanUp() {
    Mockito.reset(notificationService);
    jdbc.update(
        "DELETE FROM notification WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'notify-paid-%@farm.com')");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'notify-paid-%@farm.com'");
  }

  @Test
  @DisplayName("[NOT-02] NotificationService#notify가 예외를 던지면 지급 완료는 롤백되어 정산은 UNPAID 그대로다")
  void markPaidRollsBackWhenNotifyFails() {
    long posterId =
        MemberFixture.insert(jdbc, encoder, "notify-paid-poster@farm.com", "USER", "ACTIVE");
    long workerId =
        MemberFixture.insert(jdbc, encoder, "notify-paid-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 4, 2)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    long settlementId =
        SettlementFixture.insert(jdbc, applicationId, posterId, workerId, 120000, 1, "UNPAID");
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(status ->
            doThrow(new IllegalStateException("notify failed"))
                .when(notificationService)
                .notify(any(), any(), any(), any(), any()));

    assertThatThrownBy(() -> settlementService.markPaid(settlementId, posterId))
        .isInstanceOf(IllegalStateException.class);

    assertThat(
            jdbc.queryForMap("SELECT status, paid_at FROM settlement WHERE id = ?", settlementId))
        .containsEntry("status", "UNPAID")
        .containsEntry("paid_at", null);
  }
}
