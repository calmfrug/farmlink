package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.report.domain.MemberBlock;
import com.farmlink.report.domain.MemberBlockedEvent;
import com.farmlink.report.domain.ReportAdminRow;
import com.farmlink.report.domain.ReportLock;
import com.farmlink.report.domain.ReportStatus;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.mapper.BlockMapper;
import com.farmlink.report.mapper.ReportMapper;
import com.farmlink.report.service.ReportService;
import com.farmlink.seeker.service.SeekerPostService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;

class ReportProcessServiceTest {

  private static final long REPORT_ID = 40L;
  private static final long REPORTER_ID = 12L;
  private static final long TARGET_ID = 20L;
  private static final long ADMIN_ID = 1L;
  private static final long EXISTING_BLOCK_ID = 9L;
  private static final String COMMENT = "노쇼 이력과 신고 내용이 일치해 승인합니다.";
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final ReportMapper mapper = mock(ReportMapper.class);
  private final BlockMapper blockMapper = mock(BlockMapper.class);
  private final CommonCodeService commonCodeService = mock(CommonCodeService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
  private final ReportService service =
      new ReportService(
          mapper,
          blockMapper,
          commonCodeService,
          mock(ApplicationService.class),
          mock(JobService.class),
          mock(SeekerPostService.class),
          memberService,
          CLOCK,
          events);

  @BeforeEach
  void setUp() {
    when(mapper.findByIdForUpdate(REPORT_ID))
        .thenReturn(new ReportLock(REPORT_ID, REPORTER_ID, TARGET_ID, ReportStatus.RECEIVED));
    when(memberService.lockMixed(any(), any()))
        .thenReturn(
            List.of(
                new MemberLock(ADMIN_ID, MemberType.ADMIN, MemberStatus.ACTIVE),
                new MemberLock(REPORTER_ID, MemberType.USER, MemberStatus.ACTIVE),
                new MemberLock(TARGET_ID, MemberType.USER, MemberStatus.ACTIVE)));
    when(mapper.findAdminRowById(REPORT_ID)).thenReturn(row());
  }

  @Test
  @DisplayName(
      "[RPT-05] 승인은 report FOR UPDATE, lockMixed(신고자·대상 FOR UPDATE, 관리자 FOR SHARE), member_block INSERT, 처리 기록 순서이고 고정 시각을 processed_at에 남긴다")
  void acceptLocksInOrderThenRecordsAtFixedTime() {
    service.accept(REPORT_ID, new ProcessRequest(COMMENT), ADMIN_ID);

    InOrder order = inOrder(mapper, memberService, blockMapper, events);
    order.verify(mapper).findByIdForUpdate(REPORT_ID);
    order.verify(memberService).lockMixed(List.of(REPORTER_ID, TARGET_ID), List.of(ADMIN_ID));
    ArgumentCaptor<MemberBlock> block = ArgumentCaptor.forClass(MemberBlock.class);
    order.verify(blockMapper).insert(block.capture());
    order.verify(events).publishEvent(new MemberBlockedEvent(REPORTER_ID, TARGET_ID));
    order
        .verify(mapper)
        .process(
            REPORT_ID,
            ReportStatus.ACCEPTED,
            ADMIN_ID,
            COMMENT,
            null,
            LocalDateTime.of(2031, 4, 1, 12, 0));
    assertThat(block.getValue().getMemberLowId()).isEqualTo(REPORTER_ID);
    assertThat(block.getValue().getMemberHighId()).isEqualTo(TARGET_ID);
    assertThat(block.getValue().getReportId()).isEqualTo(REPORT_ID);
    assertThat(block.getValue().getBlockedBy()).isEqualTo(ADMIN_ID);
    assertThat(block.getValue().getReason()).isEqualTo(COMMENT);
    assertThat(block.getValue().getCreatedAt()).isEqualTo(NOW);
  }

  @Test
  @DisplayName(
      "[RPT-05] 승인의 member_block INSERT가 활성 차단 유니크에 걸리면 기존 활성 차단을 FOR SHARE로 읽어 연결하고 이벤트를 내지 않는다")
  void acceptLinksExistingBlockOnDuplicate() {
    doThrow(new DuplicateKeyException("uk_member_block_active")).when(blockMapper).insert(any());
    when(blockMapper.findActiveIdForShare(REPORTER_ID, TARGET_ID)).thenReturn(EXISTING_BLOCK_ID);

    service.accept(REPORT_ID, new ProcessRequest(COMMENT), ADMIN_ID);

    InOrder order = inOrder(mapper, memberService, blockMapper);
    order.verify(mapper).findByIdForUpdate(REPORT_ID);
    order.verify(memberService).lockMixed(List.of(REPORTER_ID, TARGET_ID), List.of(ADMIN_ID));
    order.verify(blockMapper).insert(any());
    order.verify(blockMapper).findActiveIdForShare(REPORTER_ID, TARGET_ID);
    order
        .verify(mapper)
        .process(
            REPORT_ID,
            ReportStatus.ACCEPTED,
            ADMIN_ID,
            COMMENT,
            EXISTING_BLOCK_ID,
            LocalDateTime.of(2031, 4, 1, 12, 0));
    verify(events, never()).publishEvent(any(Object.class));
  }

  @Test
  @DisplayName(
      "[RPT-04] 기각은 report FOR UPDATE, lockMixed 순서로 잠그고 DISMISSED와 고정 시각을 남기며 차단을 만들지 않는다")
  void dismissLocksInOrderThenRecordsAtFixedTime() {
    service.dismiss(REPORT_ID, new ProcessRequest(COMMENT), ADMIN_ID);

    InOrder order = inOrder(mapper, memberService);
    order.verify(mapper).findByIdForUpdate(REPORT_ID);
    order.verify(memberService).lockMixed(List.of(REPORTER_ID, TARGET_ID), List.of(ADMIN_ID));
    order
        .verify(mapper)
        .process(
            REPORT_ID,
            ReportStatus.DISMISSED,
            ADMIN_ID,
            COMMENT,
            null,
            LocalDateTime.of(2031, 4, 1, 12, 0));
    verify(blockMapper, never()).insert(any());
    verify(events, never()).publishEvent(any(Object.class));
  }

  @Test
  @DisplayName("[RPT-04] 처리된 신고를 승인하면 회원을 잠그기 전에 409 INVALID_STATE다")
  void processedReportFailsBeforeMemberLock() {
    when(mapper.findByIdForUpdate(REPORT_ID))
        .thenReturn(new ReportLock(REPORT_ID, REPORTER_ID, TARGET_ID, ReportStatus.DISMISSED));

    assertThatThrownBy(() -> service.accept(REPORT_ID, new ProcessRequest(COMMENT), ADMIN_ID))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).errorCode())
        .isEqualTo(ErrorCode.INVALID_STATE);
    verify(memberService, never()).lockMixed(any(), any());
    verify(mapper, never())
        .process(anyLong(), any(), anyLong(), any(), any(), any(LocalDateTime.class));
  }

  private static ReportAdminRow row() {
    return new ReportAdminRow(
        REPORT_ID,
        REPORTER_ID,
        "김농부",
        MemberStatus.ACTIVE,
        "SPROUT",
        TARGET_ID,
        "이일꾼",
        MemberStatus.ACTIVE,
        "SPROUT",
        "NO_SHOW",
        "약속한 날에 나오지 않았습니다.",
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        ReportStatus.ACCEPTED,
        COMMENT,
        ADMIN_ID,
        "관리자",
        null,
        LocalDateTime.of(2031, 3, 10, 9, 0),
        NOW);
  }
}
