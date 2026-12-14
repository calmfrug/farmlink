package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.report.dto.ReportCreateRequest;
import com.farmlink.report.service.ReportService;
import com.farmlink.seeker.service.SeekerPostService;
import com.farmlink.support.DeadlockWatchConfig;
import com.farmlink.support.DeadlockWatchExtension;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Import(DeadlockWatchConfig.class)
@ExtendWith(DeadlockWatchExtension.class)
class ReportSeekerPostConcurrencyTest extends IntegrationTestBase {

  @Autowired ReportService reportService;
  @Autowired SeekerPostService seekerPostService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private static final long GATE_SECONDS = 10;

  private long reporterId;
  private long authorId;
  private long adminId;
  private long seekerPostId;

  @BeforeEach
  void setUp() {
    reporterId = MemberFixture.insert(jdbc, encoder, "rsc-reporter@farm.com", "USER", "ACTIVE");
    authorId = MemberFixture.insert(jdbc, encoder, "rsc-author@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "rsc-admin@farm.com", "ADMIN", "ACTIVE");
    seekerPostId =
        SeekerPostFixture.insert(
            jdbc,
            authorId,
            "OPEN",
            LocalDateTime.now().minusDays(1),
            List.of(LocalDate.now().plusDays(5)));
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM report");
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'rsc-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[RPT-04] 관리자의 구직 글 내리기가 커밋 전이면 신고 접수는 그 글의 잠금에서 기다리고, 내리기가 커밋되면 400 INVALID_INPUT(field seekerPostId)이며 신고 행이 없다")
  void reportWaitsForHideThenRejected() throws Exception {
    ReportCreateRequest request =
        new ReportCreateRequest(authorId, "BAD_POST", "부적절한 글이라 신고합니다.", null, null, seekerPostId);
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch hideDone = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);

    BusinessException rejected;
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<?> hide =
          executor.submit(() ->
              tx.execute(s -> {
                seekerPostService.hide(seekerPostId, new ReasonRequest("허위 내용입니다."), adminId);
                hideDone.countDown();
                awaitQuietly(release);
                return null;
              }));
      assertThat(hideDone.await(GATE_SECONDS, TimeUnit.SECONDS)).isTrue();
      Future<BusinessException> report =
          executor.submit(() -> {
            try {
              reportService.create(reporterId, request);
              return null;
            } catch (BusinessException e) {
              return e;
            }
          });
      try {
        awaitReportWaiting(report);
      } finally {
        release.countDown();
      }
      hide.get();
      rejected = report.get();
    }

    assertThat(rejected).as("report must be rejected after the hide commits").isNotNull();
    assertThat(rejected.errorCode()).isEqualTo(ErrorCode.INVALID_INPUT);
    assertThat(rejected.fieldErrors()).extracting("field").containsExactly("seekerPostId");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM report WHERE seeker_post_id = ?",
                Integer.class,
                seekerPostId))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM seeker_post WHERE id = ?", String.class, seekerPostId))
        .isEqualTo("HIDDEN");
  }

  private static void awaitReportWaiting(Future<?> report) {
    JdbcTemplate root =
        new JdbcTemplate(
            new DriverManagerDataSource(
                IntegrationTestBase.jdbcUrl(), "root", IntegrationTestBase.dbPassword()));
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(GATE_SECONDS);
    while (System.nanoTime() < deadline) {
      if (report.isDone()) {
        throw new IllegalStateException("report finished without waiting for the post lock");
      }
      Integer waits =
          root.queryForObject(
              "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
      if (waits != null && waits > 0) {
        return;
      }
    }
    throw new IllegalStateException("report did not wait for the post lock");
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      latch.await(GATE_SECONDS * 2, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
