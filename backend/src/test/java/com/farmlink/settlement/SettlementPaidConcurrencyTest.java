package com.farmlink.settlement;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.settlement.service.SettlementService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class SettlementPaidConcurrencyTest extends IntegrationTestBase {

  private static final int THREADS = 100;

  @Autowired SettlementService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'sp-%@farm.com'");
  }

  @Test
  @DisplayName("[PAY-02] 같은 UNPAID 정산에 지급 완료를 100건 동시에 보내면 성공 1, INVALID_STATE 99이고 paid_at은 하나다")
  void hundredConcurrentMarkPaid() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "sp-poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "sp-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 4, 1)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    long settlementId =
        SettlementFixture.insert(jdbc, applicationId, posterId, workerId, 120000, 1, "UNPAID");

    CountDownLatch start = new CountDownLatch(1);
    int succeeded = 0;
    int invalidState = 0;
    try (var executor = Executors.newFixedThreadPool(THREADS)) {
      List<Future<Boolean>> futures = new ArrayList<>();
      for (int i = 0; i < THREADS; i++) {
        futures.add(
            executor.submit(() -> {
              start.await();
              try {
                service.markPaid(settlementId, posterId);
                return true;
              } catch (BusinessException e) {
                assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE);
                return false;
              }
            }));
      }
      start.countDown();
      for (var f : futures) {
        if (f.get()) succeeded++;
        else invalidState++;
      }
    }

    assertThat(succeeded).isEqualTo(1);
    assertThat(invalidState).isEqualTo(THREADS - 1);
    assertThat(
            jdbc.queryForMap("SELECT status, paid_at FROM settlement WHERE id = ?", settlementId))
        .containsEntry("status", "PAID")
        .doesNotContainEntry("paid_at", null);
  }
}
