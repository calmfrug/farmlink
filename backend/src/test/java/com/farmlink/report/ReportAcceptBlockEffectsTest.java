package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.dto.ReportAdminDetail;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ReportAcceptBlockEffectsTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final LocalDateTime REPORTED_AT = LocalDateTime.of(2031, 3, 30, 9, 0);
  private static final String COMMENT = "노쇼 이력과 신고 내용이 일치해 승인합니다.";

  @Autowired ReportService reportService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long aId;
  private long bId;
  private long cId;
  private long adminId;
  private LocalDate workDate;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    workDate = LocalDate.now(clock).plusDays(5);
    aId = MemberFixture.insert(jdbc, encoder, "be-a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "be-b@farm.com", "USER", "ACTIVE");
    cId = MemberFixture.insert(jdbc, encoder, "be-c@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "be-admin@farm.com", "ADMIN", "ACTIVE");
  }

  @Test
  @DisplayName(
      "[RPT-06] (E-11) A가 B의 공고에, B가 A의 공고에 APPLIED일 때 A→B 신고를 승인하면 두 지원이 CANCELED, canceled_by SYSTEM, canceled_at 기록, cancel_reason NULL이다")
  void acceptCancelsAppliedBothWays() {
    long aToB = ApplicationFixture.insert(jdbc, job(bId), aId, "APPLIED");
    long bToA = ApplicationFixture.insert(jdbc, job(aId), bId, "APPLIED");

    acceptReport(aId, bId);

    for (long id : new long[] {aToB, bToA}) {
      assertThat(
              jdbc.queryForMap(
                  "SELECT status, canceled_by, canceled_at, cancel_reason FROM job_application"
                      + " WHERE id = ?",
                  id))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM")
          .containsEntry("canceled_at", NOW_KST)
          .containsEntry("cancel_reason", null);
    }
  }

  @Test
  @DisplayName(
      "[RPT-06] (E-11) A가 B의 공고에 ACCEPTED 지원과 PENDING 근무를 가진 채 차단이 생기면 지원은 ACCEPTED, 근무는 PENDING, 공고 accepted_count는 1 그대로다")
  void acceptKeepsAcceptedWork() {
    long jobId = job(bId);
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    long accepted = ApplicationFixture.insert(jdbc, jobId, aId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, accepted, aId, workDate);

    acceptReport(aId, bId);

    assertThat(statusOf(accepted)).isEqualTo("ACCEPTED");
    assertThat(
            jdbc.queryForList(
                "SELECT attendance FROM work_schedule WHERE application_id = ?",
                String.class,
                accepted))
        .containsExactly("PENDING");
    assertThat(
            jdbc.queryForObject(
                "SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?",
                Integer.class,
                jobId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[RPT-06] (E-11) A가 제3자 C의 공고에 APPLIED일 때 A와 B 차단이 생기면 그 지원은 APPLIED로 남는다")
  void acceptKeepsAppliedToThirdParty() {
    long toThird = ApplicationFixture.insert(jdbc, job(cId), aId, "APPLIED");
    long aToB = ApplicationFixture.insert(jdbc, job(bId), aId, "APPLIED");

    acceptReport(aId, bId);

    assertThat(statusOf(aToB)).isEqualTo("CANCELED");
    assertThat(statusOf(toThird)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[RPT-06] 기존 활성 차단에 연결만 하는 승인(이벤트 없음)에서는 APPLIED 취소 리스너가 실행되지 않는다")
  void linkingExistingBlockDoesNotRunListener() {
    long existing = BlockFixture.active(jdbc, aId, bId, adminId);

    ReportAdminDetail detail = acceptReport(aId, bId);

    assertThat(detail.blockId()).isEqualTo(existing);
    verify(AopTestUtils.<ApplicationService>getUltimateTargetObject(applicationService), never())
        .cancelAppliedBetween(anyLong(), anyLong());
  }

  private ReportAdminDetail acceptReport(long reporterId, long targetId) {
    long reportId = ReportFixture.insert(jdbc, reporterId, targetId, REPORTED_AT);
    return reportService.accept(reportId, new ProcessRequest(COMMENT), adminId);
  }

  private long job(long posterId) {
    return JobFixture.insert(
        jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
  }

  private String statusOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }
}
