package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.dto.ReportAdminDetail;
import com.farmlink.report.service.BlockService;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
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
import org.springframework.transaction.annotation.Transactional;

@Transactional
class BlockReleaseEffectsTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime REPORTED_AT = LocalDateTime.of(2031, 3, 30, 9, 0);
  private static final String COMMENT = "노쇼 이력과 신고 내용이 일치해 승인합니다.";
  private static final String REASON = "두 회원이 오해를 풀었다고 알려 왔습니다.";

  @Autowired ReportService reportService;
  @Autowired BlockService blockService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long aId;
  private long bId;
  private long adminId;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    aId = MemberFixture.insert(jdbc, encoder, "br-a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "br-b@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "br-admin@farm.com", "ADMIN", "ACTIVE");
  }

  @Test
  @DisplayName("[RPT-07] 차단 때 SYSTEM 취소된 지원은 차단을 해제해도 CANCELED로 남는다")
  void releaseKeepsCanceledApplication() {
    long jobId =
        JobFixture.insert(
            jdbc,
            bId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(5)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, aId, "APPLIED");
    long blockId = accept(aId, bId).blockId();

    blockService.release(blockId, new ReasonRequest(REASON), adminId);

    assertThat(
            jdbc.queryForObject(
                "SELECT released_by FROM member_block WHERE id = ?", Long.class, blockId))
        .isEqualTo(adminId);
    assertThat(
            jdbc.queryForMap(
                "SELECT status, canceled_by FROM job_application WHERE id = ?", applicationId))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
  }

  @Test
  @DisplayName("[RPT-07] A와 B 차단을 해제한 뒤 A→B 새 신고를 승인하면 새 활성 차단이 생기고 두 회원 사이 차단 행은 2행, 활성은 1행이다")
  void newBlockAfterRelease() {
    long first = accept(aId, bId).blockId();
    blockService.release(first, new ReasonRequest(REASON), adminId);

    long second = accept(aId, bId).blockId();

    assertThat(second).isNotEqualTo(first);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_block WHERE member_low_id = ? AND member_high_id = ?",
                Integer.class,
                aId,
                bId))
        .isEqualTo(2);
    assertThat(
            jdbc.queryForList(
                "SELECT id FROM member_block WHERE member_low_id = ? AND member_high_id = ?"
                    + " AND released_at IS NULL",
                Long.class,
                aId,
                bId))
        .containsExactly(second);
  }

  private ReportAdminDetail accept(long reporterId, long targetId) {
    long reportId = ReportFixture.insert(jdbc, reporterId, targetId, REPORTED_AT);
    return reportService.accept(reportId, new ProcessRequest(COMMENT), adminId);
  }
}
