package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.PasswordHashProperties.Seats;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberWithdrawnEvent;
import com.farmlink.member.dto.WithdrawRequest;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberAccountService;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import com.farmlink.member.service.PasswordHasher;
import com.farmlink.member.service.SignupLimiter;
import com.farmlink.member.service.WithdrawalGuard;
import com.farmlink.support.PasswordAttempts;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

class MemberWithdrawServiceTest {

  private static final long MEMBER_ID = 7L;
  private static final String HASH = "hashed";
  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime WITHDRAWN_AT = LocalDateTime.of(2030, 1, 2, 12, 4, 5);

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final PasswordEncoder encoder = mock(PasswordEncoder.class);
  private final WithdrawalGuard guard = mock(WithdrawalGuard.class);
  private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
  private final MemberService memberService =
      new MemberService(
          mapper,
          mock(MemberHistoryMapper.class),
          mock(CommonCodeService.class),
          FIXED,
          List.of(guard),
          events,
          new AdminOtpProperties(false));
  private final MemberAccountService service =
      new MemberAccountService(
          memberService,
          mock(MemberAdminService.class),
          new PasswordHasher(
              encoder, new PasswordHashProperties(1, new Seats(1, 1, 1), Duration.ZERO)),
          mock(SignupLimiter.class),
          PasswordAttempts.limiter());

  @ParameterizedTest
  @EnumSource(
      value = MemberStatus.class,
      names = {"SUSPENDED", "WITHDRAWN"})
  @DisplayName(
      "[MEM-04] 잠그기 전에 읽은 본인 상태가 SUSPENDED·WITHDRAWN이면 withdraw는 비밀번호를 확인하기 전에 409 INVALID_STATE다")
  void notActiveBeforePasswordCheck(MemberStatus status) {
    Member member = found(status);
    when(encoder.matches(anyString(), anyString())).thenReturn(true);

    assertThatThrownBy(
            () -> service.withdraw(MEMBER_ID, new WithdrawRequest("farm1234"), "127.0.0.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(mapper).findPasswordById(MEMBER_ID);
    verify(member).getStatus();
    verify(encoder, never()).matches(any(), any());
    verify(guard, never()).check(any());
    verify(mapper, never()).withdraw(any(), any(), any(), any());
  }

  @Test
  @DisplayName(
      "[MEM-04] withdraw는 비밀번호 → 잠금 → 탈퇴 검사 → 비식별(주입된 Clock 시각) → MemberWithdrawnEvent 순서로 처리한다")
  void withdrawsInOrderWithClockTime() {
    Member member = found(MemberStatus.ACTIVE);
    when(encoder.matches("farm1234", HASH)).thenReturn(true);

    service.withdraw(MEMBER_ID, new WithdrawRequest("farm1234"), "127.0.0.1");

    InOrder order = inOrder(mapper, member, encoder, guard, events);
    order.verify(mapper).findPasswordById(MEMBER_ID);
    order.verify(encoder).matches("farm1234", HASH);
    order.verify(mapper).findByIdForUpdate(MEMBER_ID);
    order.verify(guard).check(MEMBER_ID);
    order.verify(mapper).withdraw(MEMBER_ID, "withdrawn_7@deleted.local", "탈퇴회원", WITHDRAWN_AT);
    order.verify(events).publishEvent(new MemberWithdrawnEvent(MEMBER_ID));
  }

  @Test
  @DisplayName("[MEM-05] 탈퇴 검사가 WITHDRAW_BLOCKED를 던지면 비식별과 이벤트 발행을 하지 않는다")
  void guardBlocksBeforeAnonymize() {
    found(MemberStatus.ACTIVE);
    when(encoder.matches("farm1234", HASH)).thenReturn(true);
    doThrow(new BusinessException(ErrorCode.WITHDRAW_BLOCKED)).when(guard).check(MEMBER_ID);

    assertThatThrownBy(
            () -> service.withdraw(MEMBER_ID, new WithdrawRequest("farm1234"), "127.0.0.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.WITHDRAW_BLOCKED));

    verify(mapper, never()).withdraw(any(), any(), any(), any());
    verify(events, never()).publishEvent(any(Object.class));
  }

  @Test
  @DisplayName("[MEM-04] 잠근 비밀번호가 확인한 것과 같으면 withdraw는 주입된 Clock 시각으로 비식별한다")
  void withdrawsWhenPasswordIsUnchanged() {
    found(MemberStatus.ACTIVE);

    memberService.withdraw(MEMBER_ID, HASH);

    verify(mapper).withdraw(MEMBER_ID, "withdrawn_7@deleted.local", "탈퇴회원", WITHDRAWN_AT);
  }

  @Test
  @DisplayName("[MEM-04] 비밀번호를 확인하는 사이 상태가 SUSPENDED로 바뀌었으면 잠근 뒤 409 INVALID_STATE이고 비식별하지 않는다")
  void suspendedWhileHashing() {
    Member member = found(MemberStatus.ACTIVE);
    when(member.getStatus()).thenReturn(MemberStatus.ACTIVE, MemberStatus.SUSPENDED);
    when(encoder.matches("farm1234", HASH)).thenReturn(true);

    assertThatThrownBy(
            () -> service.withdraw(MEMBER_ID, new WithdrawRequest("farm1234"), "127.0.0.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(mapper, never()).withdraw(any(), any(), any(), any());
  }

  private Member found(MemberStatus status) {
    Member member = mock(Member.class);
    when(member.getId()).thenReturn(MEMBER_ID);
    when(member.getStatus()).thenReturn(status);
    when(member.getPassword()).thenReturn(HASH);
    when(mapper.findPasswordById(MEMBER_ID)).thenReturn(member);
    when(mapper.findByIdForUpdate(MEMBER_ID)).thenReturn(member);
    return member;
  }
}
