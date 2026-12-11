package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.service.MemberService;
import com.farmlink.report.domain.BlockLock;
import com.farmlink.report.domain.BlockPair;
import com.farmlink.report.domain.BlockRow;
import com.farmlink.report.mapper.BlockMapper;
import com.farmlink.report.service.BlockService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class BlockServiceTest {

  private static final long BLOCK_ID = 7L;
  private static final long LOW_ID = 12L;
  private static final long HIGH_ID = 20L;
  private static final long ADMIN_ID = 1L;
  private static final String REASON = "두 회원이 오해를 풀었다고 알려 왔습니다.";
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final BlockMapper mapper = mock(BlockMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final BlockService service = new BlockService(mapper, memberService, CLOCK);

  @BeforeEach
  void setUp() {
    when(mapper.findPairById(BLOCK_ID)).thenReturn(new BlockPair(LOW_ID, HIGH_ID));
    when(mapper.findByIdForUpdate(BLOCK_ID)).thenReturn(new BlockLock(BLOCK_ID, null));
    when(mapper.findRowById(BLOCK_ID)).thenReturn(releasedRow());
  }

  @Test
  @DisplayName(
      "[RPT-07] 해제는 member_block 일반 SELECT, lockMixed(두 회원 FOR UPDATE, 관리자 FOR SHARE), member_block FOR UPDATE, 해제 기록 순서이고 고정 시각을 released_at에 남긴다")
  void releaseLocksInOrderThenRecordsAtFixedTime() {
    service.release(BLOCK_ID, new ReasonRequest(REASON), ADMIN_ID);

    InOrder order = inOrder(mapper, memberService);
    order.verify(mapper).findPairById(BLOCK_ID);
    order.verify(memberService).lockMixed(List.of(LOW_ID, HIGH_ID), List.of(ADMIN_ID));
    order.verify(mapper).findByIdForUpdate(BLOCK_ID);
    order.verify(mapper).release(BLOCK_ID, NOW, ADMIN_ID, REASON);
  }

  @Test
  @DisplayName("[RPT-07] 잠근 뒤 다시 읽은 차단이 이미 해제됐으면 409 INVALID_STATE이고 해제 기록을 쓰지 않는다")
  void releasedAfterLockIsInvalidState() {
    when(mapper.findByIdForUpdate(BLOCK_ID)).thenReturn(new BlockLock(BLOCK_ID, NOW.minusDays(1)));

    assertThatThrownBy(() -> service.release(BLOCK_ID, new ReasonRequest(REASON), ADMIN_ID))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).errorCode())
        .isEqualTo(ErrorCode.INVALID_STATE);
    verify(memberService).lockMixed(List.of(LOW_ID, HIGH_ID), List.of(ADMIN_ID));
    verify(mapper, never()).release(any(), any(), any(), any());
  }

  @Test
  @DisplayName("[RPT-07] 없는 차단을 해제하면 회원을 잠그기 전에 404 NOT_FOUND다")
  void missingBlockFailsBeforeMemberLock() {
    when(mapper.findPairById(BLOCK_ID)).thenReturn(null);

    assertThatThrownBy(() -> service.release(BLOCK_ID, new ReasonRequest(REASON), ADMIN_ID))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).errorCode())
        .isEqualTo(ErrorCode.NOT_FOUND);
    verify(memberService, never()).lockMixed(any(), any());
  }

  private static BlockRow releasedRow() {
    return new BlockRow(
        BLOCK_ID,
        LOW_ID,
        "김농부",
        HIGH_ID,
        "이일꾼",
        null,
        "거래 중 폭언이 있었습니다.",
        ADMIN_ID,
        "관리자",
        LocalDateTime.of(2031, 3, 1, 9, 0),
        NOW,
        ADMIN_ID,
        "관리자",
        REASON);
  }
}
