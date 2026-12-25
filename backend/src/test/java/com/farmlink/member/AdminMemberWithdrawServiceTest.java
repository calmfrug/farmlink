package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.admin.service.AdminAccessLogService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberActivityRow;
import com.farmlink.member.domain.MemberHistoryAction;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.domain.MemberWithdrawnEvent;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import com.farmlink.member.service.WithdrawalGuard;
import com.farmlink.support.PasswordAttempts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;

class AdminMemberWithdrawServiceTest {

  private static final long TARGET_ID = 9L;
  private static final long ADMIN_ID = 3L;
  private static final String REASON = "허위 정보로 가입한 사실이 확인됨";
  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 2, 12, 4, 5);

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final MemberHistoryMapper historyMapper = mock(MemberHistoryMapper.class);
  private final WithdrawalGuard guard = mock(WithdrawalGuard.class);
  private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
  private final CommonCodeService commonCodeService = mock(CommonCodeService.class);
  private final MemberService memberService =
      new MemberService(
          mapper,
          historyMapper,
          commonCodeService,
          FIXED,
          List.of(guard),
          events,
          new AdminOtpProperties(false));
  private final MemberAdminService service =
      new MemberAdminService(
          mapper,
          historyMapper,
          memberService,
          commonCodeService,
          JsonMapper.builder().build(),
          FIXED,
          events,
          mock(AdminAccessLogService.class),
          PasswordAttempts.limiter());

  @Test
  @DisplayName(
      "[MEM-06] withdraw는 대상 FOR UPDATE·관리자 FOR SHARE id 오름차순 잠금 → 상태 확인 → 탈퇴 검사 → 비식별(주입된 Clock 시각) → 이력 → MemberWithdrawnEvent 순서로 처리한다")
  void withdrawsInOrderWithClockTime() {
    lockedTarget(MemberType.USER, MemberStatus.ACTIVE);
    Member member = detail();
    when(mapper.findById(TARGET_ID)).thenReturn(member);
    when(mapper.findActivity(any(), any()))
        .thenReturn(new MemberActivityRow(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));

    service.withdraw(TARGET_ID, new ReasonRequest(REASON), ADMIN_ID);

    InOrder order = inOrder(mapper, guard, historyMapper, events);
    order.verify(mapper).lockRowForShare(ADMIN_ID);
    order.verify(mapper).lockRowForUpdate(TARGET_ID);
    order.verify(guard).check(TARGET_ID);
    order.verify(mapper).withdraw(TARGET_ID, "withdrawn_9@deleted.local", "탈퇴회원", NOW);
    order.verify(historyMapper).anonymizeByMemberId(TARGET_ID);
    order
        .verify(historyMapper)
        .insert(
            TARGET_ID,
            ADMIN_ID,
            MemberHistoryAction.WITHDRAW,
            "{\"status\":{\"before\":\"ACTIVE\",\"after\":\"WITHDRAWN\"}}",
            REASON,
            NOW);
    order.verify(events).publishEvent(new MemberWithdrawnEvent(TARGET_ID));
  }

  @Test
  @DisplayName("[MEM-06] 대상이 ADMIN이거나 WITHDRAWN이면 탈퇴 검사·비식별·이력·이벤트 없이 409 INVALID_STATE다")
  void rejectsAdminAndWithdrawnBeforeGuards() {
    for (MemberLock lock :
        List.of(
            new MemberLock(TARGET_ID, MemberType.ADMIN, MemberStatus.ACTIVE),
            new MemberLock(TARGET_ID, MemberType.USER, MemberStatus.WITHDRAWN))) {
      when(mapper.lockRowForUpdate(TARGET_ID)).thenReturn(lock);

      assertThatThrownBy(() -> service.withdraw(TARGET_ID, new ReasonRequest(REASON), ADMIN_ID))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    }

    verify(guard, never()).check(any());
    verify(mapper, never()).withdraw(any(), any(), any(), any());
    verify(historyMapper, never()).insert(any(), any(), any(), any(), any(), any());
    verify(events, never()).publishEvent(any(Object.class));
  }

  @Test
  @DisplayName("[MEM-06] 탈퇴 검사가 WITHDRAW_BLOCKED를 던지면 비식별·이력·이벤트가 없다")
  void guardBlocks() {
    lockedTarget(MemberType.USER, MemberStatus.ACTIVE);
    doThrow(new BusinessException(ErrorCode.WITHDRAW_BLOCKED)).when(guard).check(TARGET_ID);

    assertThatThrownBy(() -> service.withdraw(TARGET_ID, new ReasonRequest(REASON), ADMIN_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.WITHDRAW_BLOCKED));

    verify(mapper, never()).withdraw(any(), any(), any(), any());
    verify(historyMapper, never()).insert(any(), any(), any(), any(), any(), any());
    verify(events, never()).publishEvent(any(Object.class));
  }

  private void lockedTarget(MemberType type, MemberStatus status) {
    when(mapper.lockRowForUpdate(TARGET_ID)).thenReturn(new MemberLock(TARGET_ID, type, status));
    when(mapper.lockRowForShare(ADMIN_ID))
        .thenReturn(new MemberLock(ADMIN_ID, MemberType.ADMIN, MemberStatus.ACTIVE));
  }

  private Member detail() {
    Member member = mock(Member.class);
    when(member.getCreatedAt()).thenReturn(NOW);
    return member;
  }
}
