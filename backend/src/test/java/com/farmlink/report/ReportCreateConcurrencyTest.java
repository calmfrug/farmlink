package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.report.dto.ReportCreateRequest;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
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

class ReportCreateConcurrencyTest extends IntegrationTestBase {

  private static final int THREADS = 2;

  @Autowired ReportService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM report");
    jdbc.update("DELETE FROM member WHERE email LIKE 'rpc-%@farm.com'");
  }

  @Test
  @DisplayName("[RPT-02] A가 B를 같은 내용으로 동시에 2건 신고하면 1건 성공, 1건 DUPLICATE이고 RECEIVED 신고는 1행이다")
  void twoConcurrentReports() throws Exception {
    long reporterId = MemberFixture.insert(jdbc, encoder, "rpc-a@farm.com", "USER", "ACTIVE");
    long targetId = MemberFixture.insert(jdbc, encoder, "rpc-b@farm.com", "USER", "ACTIVE");
    ReportCreateRequest request =
        new ReportCreateRequest(targetId, "NO_SHOW", "약속한 날에 나오지 않았습니다.", null, null, null);

    CountDownLatch start = new CountDownLatch(1);
    int succeeded = 0;
    int duplicate = 0;
    try (var executor = Executors.newFixedThreadPool(THREADS)) {
      List<Future<Boolean>> futures = new ArrayList<>();
      for (int i = 0; i < THREADS; i++) {
        futures.add(
            executor.submit(() -> {
              start.await();
              try {
                service.create(reporterId, request);
                return true;
              } catch (BusinessException e) {
                assertThat(e.errorCode()).isEqualTo(ErrorCode.DUPLICATE);
                return false;
              }
            }));
      }
      start.countDown();
      for (var f : futures) {
        if (f.get()) succeeded++;
        else duplicate++;
      }
    }

    assertThat(succeeded).isEqualTo(1);
    assertThat(duplicate).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM report WHERE reporter_id = ? AND target_id = ?"
                    + " AND status = 'RECEIVED'",
                Integer.class,
                reporterId,
                targetId))
        .isEqualTo(1);
  }
}
