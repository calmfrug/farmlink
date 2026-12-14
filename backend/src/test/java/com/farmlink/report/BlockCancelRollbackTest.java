package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.AopTestUtils;

class BlockCancelRollbackTest extends SpyBeansIntegrationTestBase {

  @Autowired ReportService reportService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    Mockito.reset(applicationService);
    jdbc.update("UPDATE report SET block_id = NULL");
    jdbc.update("DELETE FROM member_block");
    jdbc.update("DELETE FROM report");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'bcr-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[RPT-06] cancelAppliedBetween이 예외를 던지면 신고 승인 전체가 롤백되어 신고는 RECEIVED, 차단 행은 없고 지원은 APPLIED다")
  void listenerFailureRollsBackReportAndBlock() {
    long aId = MemberFixture.insert(jdbc, encoder, "bcr-a@farm.com", "USER", "ACTIVE");
    long bId = MemberFixture.insert(jdbc, encoder, "bcr-b@farm.com", "USER", "ACTIVE");
    long adminId = MemberFixture.insert(jdbc, encoder, "bcr-admin@farm.com", "ADMIN", "ACTIVE");
    long applicationId =
        ApplicationFixture.insert(jdbc, JobFixture.insert(jdbc, bId, "OPEN"), aId, "APPLIED");
    long reportId = ReportFixture.insert(jdbc, aId, bId, LocalDateTime.of(2031, 3, 30, 9, 0));
    doThrow(new IllegalStateException("listener failure"))
        .when(AopTestUtils.<ApplicationService>getUltimateTargetObject(applicationService))
        .cancelAppliedBetween(anyLong(), anyLong());

    assertThatThrownBy(() ->
            reportService.accept(reportId, new ProcessRequest("노쇼 이력과 신고 내용이 일치해 승인합니다."), adminId))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("listener failure");

    assertThat(
            jdbc.queryForObject("SELECT status FROM report WHERE id = ?", String.class, reportId))
        .isEqualTo("RECEIVED");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member_block", Integer.class)).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo("APPLIED");
  }
}
