package com.farmlink.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.PasswordHashProperties;
import com.farmlink.member.PasswordHashProperties.Seats;
import com.farmlink.member.dto.ChangePasswordRequest;
import com.farmlink.member.service.PasswordAttemptLimiter.Kind;
import com.farmlink.support.PasswordAttempts;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordChangeLockServiceTest {

  private static final long MEMBER_ID = 7L;
  private static final String IP = "10.0.0.1";
  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));

  private final MemberService memberService = mock(MemberService.class);
  private final PasswordEncoder encoder = mock(PasswordEncoder.class);
  private final PasswordAttemptLimiter limiter = PasswordAttempts.limiter(FIXED);
  private final MemberAccountService service =
      new MemberAccountService(
          memberService,
          mock(MemberAdminService.class),
          new PasswordHasher(
              encoder, new PasswordHashProperties(1, new Seats(1, 1, 1), Duration.ZERO)),
          mock(SignupLimiter.class),
          limiter);

  @Test
  @DisplayName(
      "[MEM-03] 현재 비밀번호를 계산하는 사이 같은 회원과 IP가 잠기면 맞는 비밀번호여도 423 PASSWORD_LOCKED이고 비밀번호를 바꾸지 않는다")
  void lockedWhileHashing() {
    when(memberService.getActivePasswordHash(MEMBER_ID)).thenReturn("hash");
    when(encoder.matches(anyString(), eq("hash")))
        .thenAnswer(invocation -> {
          for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
            limiter.record(Kind.CURRENT_PASSWORD, String.valueOf(MEMBER_ID), IP, false);
          }
          return true;
        });

    assertThatThrownBy(() ->
            service.checkPasswordChange(
                MEMBER_ID, new ChangePasswordRequest("farm1234", "newfarm5678"), IP))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.PASSWORD_LOCKED));

    verify(memberService, never()).changePassword(any(), any(), any());
  }
}
