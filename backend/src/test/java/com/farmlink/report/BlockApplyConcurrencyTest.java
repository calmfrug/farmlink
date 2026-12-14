package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.dto.ApplyRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class BlockApplyConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final String COMMENT = "노쇼 이력과 신고 내용이 일치해 승인합니다.";

  @Autowired ReportService reportService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("UPDATE report SET block_id = NULL");
    jdbc.update("DELETE FROM member_block");
    jdbc.update("DELETE FROM report");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'bac-%@farm.com'");
  }

  @RepeatedTest(20)
  @DisplayName(
      "[RPT-06] A의 B 공고 지원과 A→B 신고 승인을 동시에 보내면 승인은 성공하고, 지원은 BLOCKED로 실패하거나 SYSTEM 취소되어 APPLIED 지원과 활성 차단이 함께 남지 않는다")
  void applyRacesWithBlock() throws Exception {
    long aId = MemberFixture.insert(jdbc, encoder, "bac-a@farm.com", "USER", "ACTIVE");
    long bId = MemberFixture.insert(jdbc, encoder, "bac-b@farm.com", "USER", "ACTIVE");
    long adminId = MemberFixture.insert(jdbc, encoder, "bac-admin@farm.com", "ADMIN", "ACTIVE");
    LocalDate workDate = LocalDate.now(clock).plusDays(5);
    long jobId =
        JobFixture.insert(jdbc, bId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    long reportId = ReportFixture.insert(jdbc, aId, bId, LocalDateTime.of(2031, 3, 30, 9, 0));

    List<ErrorCode> outcomes =
        runTogether(
            () -> applicationService.apply(jobId, aId, new ApplyRequest(List.of(workDate))),
            () -> reportService.accept(reportId, new ProcessRequest(COMMENT), adminId));

    ErrorCode applyOutcome = outcomes.get(0);
    assertThat(outcomes.get(1)).isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_block WHERE released_at IS NULL", Integer.class))
        .isEqualTo(1);
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT status, canceled_by FROM job_application WHERE job_post_id = ?", jobId);
    if (applyOutcome == null) {
      assertThat(rows).hasSize(1);
      assertThat(rows.get(0))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
    } else {
      assertThat(applyOutcome).isEqualTo(ErrorCode.BLOCKED);
      assertThat(rows).isEmpty();
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE applicant_id = ? AND status = 'APPLIED'",
                Integer.class,
                aId))
        .isZero();
  }

  private List<ErrorCode> runTogether(Callable<?>... calls) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    List<ErrorCode> outcomes = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(calls.length)) {
      List<Future<ErrorCode>> futures = new ArrayList<>();
      for (Callable<?> call : calls) {
        futures.add(
            executor.submit(() -> {
              start.await();
              try {
                call.call();
                return null;
              } catch (BusinessException e) {
                return e.errorCode();
              }
            }));
      }
      start.countDown();
      for (Future<ErrorCode> future : futures) {
        outcomes.add(future.get());
      }
    }
    return outcomes;
  }
}
