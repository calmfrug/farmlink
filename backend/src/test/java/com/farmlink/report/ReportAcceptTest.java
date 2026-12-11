package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.report.domain.MemberBlockedEvent;
import com.farmlink.report.domain.ReportStatus;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.dto.ReportAdminDetail;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

@Transactional
@RecordApplicationEvents
class ReportAcceptTest extends IntegrationTestBase {

  private static final String COMMENT = "노쇼 이력과 신고 내용이 일치해 승인합니다.";
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 10, 9, 0);

  @Autowired ReportService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired ApplicationEvents events;

  private long aId;
  private long bId;
  private long adminId;

  @BeforeEach
  void setUp() {
    aId = MemberFixture.insert(jdbc, encoder, "a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "b@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
  }

  @Test
  @DisplayName("[RPT-05] 활성 차단이 없는 두 ACTIVE 회원의 신고를 승인하면 두 회원의 status는 그대로 ACTIVE다(정지 없음)")
  void acceptDoesNotSuspend() {
    long id = ReportFixture.insert(jdbc, bId, aId, CREATED_AT);

    ReportAdminDetail detail = service.accept(id, new ProcessRequest(COMMENT), adminId);

    assertThat(detail.status()).isEqualTo(ReportStatus.ACCEPTED);
    assertThat(memberStatus(aId)).isEqualTo("ACTIVE");
    assertThat(memberStatus(bId)).isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName(
      "[RPT-05] 활성 차단이 없는 두 ACTIVE 회원의 신고를 승인하면 같은 트랜잭션에서 MemberBlockedEvent(lowId, highId)가 1번 발행된다")
  void acceptPublishesBlockedEventOnce() {
    long id = ReportFixture.insert(jdbc, bId, aId, CREATED_AT);

    ReportAdminDetail detail = service.accept(id, new ProcessRequest(COMMENT), adminId);

    assertThat(detail.blockId()).isNotNull();
    assertThat(events.stream(MemberBlockedEvent.class))
        .containsExactly(new MemberBlockedEvent(Math.min(aId, bId), Math.max(aId, bId)));
  }

  @Test
  @DisplayName(
      "[RPT-05] 두 회원 사이 활성 차단이 이미 있을 때 다른 신고를 승인하면 새 행이 생기지 않고 block_id는 기존 차단 id이며 이벤트가 없다")
  void acceptLinksExistingActiveBlock() {
    long existing = BlockFixture.active(jdbc, aId, bId, adminId);
    long id = ReportFixture.insert(jdbc, aId, bId, CREATED_AT);

    ReportAdminDetail detail = service.accept(id, new ProcessRequest(COMMENT), adminId);

    assertThat(detail.status()).isEqualTo(ReportStatus.ACCEPTED);
    assertThat(detail.blockId()).isEqualTo(existing);
    assertThat(reportRow(id).get("block_id")).isEqualTo(existing);
    assertThat(blockCount()).isEqualTo(1);
    assertThat(events.stream(MemberBlockedEvent.class)).isEmpty();
  }

  @Test
  @DisplayName("[RPT-05] 두 회원 사이에 해제된 차단만 있을 때 승인하면 새 활성 차단이 생긴다")
  void acceptAfterReleasedBlockCreatesNewOne() {
    long released = BlockFixture.released(jdbc, aId, bId, adminId);
    long id = ReportFixture.insert(jdbc, aId, bId, CREATED_AT);

    ReportAdminDetail detail = service.accept(id, new ProcessRequest(COMMENT), adminId);

    assertThat(detail.blockId()).isNotNull().isNotEqualTo(released);
    assertThat(blockCount()).isEqualTo(2);
    assertThat(
            jdbc.queryForObject(
                "SELECT id FROM member_block WHERE released_at IS NULL", Long.class))
        .isEqualTo(detail.blockId());
    assertThat(reportRow(id).get("block_id")).isEqualTo(detail.blockId());
    assertThat(events.stream(MemberBlockedEvent.class)).hasSize(1);
  }

  @Test
  @DisplayName(
      "[RPT-05] (E-12) 대상이 WITHDRAWN인 신고를 승인하면 ACCEPTED, block_id NULL, 응답 blockId null, 이벤트 없음이다")
  void acceptWithdrawnTargetSkipsBlock() {
    long withdrawnId = MemberFixture.insert(jdbc, encoder, "gone@farm.com", "USER", "WITHDRAWN");
    long id = ReportFixture.insert(jdbc, aId, withdrawnId, CREATED_AT);

    ReportAdminDetail detail = service.accept(id, new ProcessRequest(COMMENT), adminId);

    assertThat(detail.status()).isEqualTo(ReportStatus.ACCEPTED);
    assertThat(detail.blockId()).isNull();
    Map<String, Object> row = reportRow(id);
    assertThat(row.get("status")).isEqualTo("ACCEPTED");
    assertThat(row.get("block_id")).isNull();
    assertThat(blockCount()).isZero();
    assertThat(events.stream(MemberBlockedEvent.class)).isEmpty();
  }

  @Test
  @DisplayName("[RPT-05] (E-12) 신고자가 WITHDRAWN인 신고를 승인하면 ACCEPTED, block_id NULL, 차단 행 없음이다")
  void acceptWithdrawnReporterSkipsBlock() {
    long withdrawnId = MemberFixture.insert(jdbc, encoder, "gone@farm.com", "USER", "WITHDRAWN");
    long id = ReportFixture.insert(jdbc, withdrawnId, bId, CREATED_AT);

    ReportAdminDetail detail = service.accept(id, new ProcessRequest(COMMENT), adminId);

    assertThat(detail.status()).isEqualTo(ReportStatus.ACCEPTED);
    Map<String, Object> row = reportRow(id);
    assertThat(row.get("status")).isEqualTo("ACCEPTED");
    assertThat(row.get("block_id")).isNull();
    assertThat(blockCount()).isZero();
  }

  private String memberStatus(long id) {
    return jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, id);
  }

  private Map<String, Object> reportRow(long id) {
    return jdbc.queryForMap("SELECT * FROM report WHERE id = ?", id);
  }

  private int blockCount() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM member_block", Integer.class);
  }
}
