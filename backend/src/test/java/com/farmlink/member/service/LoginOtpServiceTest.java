package com.farmlink.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberOtp;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.domain.TotpCodes;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.PasswordAttemptLimiter.Kind;
import com.farmlink.support.OtpSecrets;
import com.farmlink.support.PasswordAttempts;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class LoginOtpServiceTest {

  private static final long ID = 7L;
  private static final Instant INSTANT = Instant.parse("2030-01-02T03:04:05Z");
  private static final long NOW = INSTANT.getEpochSecond();
  private static final long STEP = NOW / 30;
  private static final Clock FIXED = Clock.fixed(INSTANT, ZoneId.of("Asia/Seoul"));
  private static final byte[] SECRET = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final PasswordAttemptLimiter limiter = PasswordAttempts.limiter(FIXED);
  private final LoginAttemptService service =
      new LoginAttemptService(mapper, memberService, limiter, OtpSecrets.cipher(2), FIXED);
  private Member member;

  @Test
  @DisplayName("[MEM-13] 인증 앱을 등록한 관리자가 인증번호 없이 로그인하면 인증번호 필요 결과이고 인증번호 실패를 세지 않는다")
  void otpRequired() {
    stub(MemberType.ADMIN, true, null);

    for (int i = 0; i < 5; i++) {
      assertThat(service.settle(stubbed(), true, null)).isEqualTo(new LoginResult.OtpRequired());
    }
    assertThat(otpLocked()).isFalse();
  }

  @Test
  @DisplayName("[MEM-13] 고정 시계의 지금 간격 인증번호면 로그인되고 그 간격을 마지막 간격으로 쓴다")
  void correctOtp() {
    stub(MemberType.ADMIN, true, null);
    MemberMe me = mock(MemberMe.class);
    when(memberService.toMemberMe(any())).thenReturn(me);

    assertThat(service.settle(stubbed(), true, TotpCodes.at(SECRET, NOW)))
        .isEqualTo(new LoginResult.LoggedIn(me, 0));
    verify(mapper).updateOtpLastStep(ID, STEP);
  }

  @Test
  @DisplayName("[MEM-13] 옛 키로 암호화한 비밀값은 맞는 인증번호로 로그인할 때만 지금 키로 다시 쓰고, 지금 키의 비밀값은 쓰지 않는다")
  void reencryptsSecretOfOldKey() {
    MemberMe me = mock(MemberMe.class);
    when(memberService.toMemberMe(any())).thenReturn(me);
    OtpSecretCipher current = OtpSecrets.cipher(2);
    stub(MemberType.ADMIN, true, null);
    when(mapper.findOtp(ID)).thenReturn(stored(OtpSecrets.cipher(1).encrypt(SECRET)));

    service.settle(stubbed(), true, TotpCodes.wrong(SECRET, NOW));
    verify(mapper, never()).updateOtpSecret(any(), any());
    assertThat(service.settle(stubbed(), true, TotpCodes.at(SECRET, NOW)))
        .isEqualTo(new LoginResult.LoggedIn(me, 0));

    ArgumentCaptor<byte[]> written = ArgumentCaptor.forClass(byte[].class);
    verify(mapper).updateOtpSecret(eq(ID), written.capture());
    assertThat(current.needsReencrypt(written.getValue())).isFalse();
    assertThat(current.decrypt(written.getValue())).isEqualTo(SECRET);

    when(mapper.findOtp(ID)).thenReturn(stored(written.getValue()));
    assertThat(service.settle(stubbed(), true, TotpCodes.at(SECRET, NOW)))
        .isEqualTo(new LoginResult.LoggedIn(me, 0));
    verify(mapper, times(1)).updateOtpSecret(any(), any());
  }

  @Test
  @DisplayName("[MEM-13] 틀린 인증번호는 인증번호 실패 결과이고 회원 id의 인증번호 실패를 1 올린다")
  void wrongOtp() {
    stub(MemberType.ADMIN, true, null);

    assertThat(service.settle(stubbed(), true, TotpCodes.wrong(SECRET, NOW)))
        .isEqualTo(new LoginResult.OtpInvalid());
    recordOtpFailures(3);
    assertThat(otpLocked()).isFalse();
    recordOtpFailures(1);
    assertThat(otpLocked()).isTrue();
    verify(mapper, never()).updateOtpLastStep(any(), anyLong());
  }

  @Test
  @DisplayName("[MEM-13] 마지막으로 받은 간격의 인증번호를 다시 보내면 인증번호 실패 결과다")
  void replayedOtp() {
    stub(MemberType.ADMIN, true, STEP);

    assertThat(service.settle(stubbed(), true, TotpCodes.at(SECRET, NOW)))
        .isEqualTo(new LoginResult.OtpInvalid());
  }

  @Test
  @DisplayName("[MEM-13] 인증번호를 5회 틀리면 잠금 결과이고, 잠긴 동안은 맞는 번호도 계산하지 않고 잠금 결과다")
  void locksAfterFailures() {
    stub(MemberType.ADMIN, true, null);
    String wrong = TotpCodes.wrong(SECRET, NOW);
    for (int i = 0; i < 4; i++) {
      assertThat(service.settle(stubbed(), true, wrong)).isEqualTo(new LoginResult.OtpInvalid());
    }
    assertThat(service.settle(stubbed(), true, wrong)).isEqualTo(new LoginResult.OtpInvalid());

    assertThat(service.settle(stubbed(), true, TotpCodes.at(SECRET, NOW)))
        .isEqualTo(new LoginResult.Locked());
    assertThat(otpLocked()).isTrue();
    verify(mapper, never()).updateOtpLastStep(any(), anyLong());
  }

  @Test
  @DisplayName("[MEM-13] 인증 앱을 등록하지 않은 관리자와 일반회원은 인증번호를 보지 않는다")
  void otpIgnoredWithoutRegistration() {
    MemberMe me = mock(MemberMe.class);
    when(memberService.toMemberMe(any())).thenReturn(me);
    stub(MemberType.ADMIN, false, null);
    assertThat(service.settle(stubbed(), true, null)).isEqualTo(new LoginResult.LoggedIn(me, 0));

    stub(MemberType.USER, true, null);
    assertThat(service.settle(stubbed(), true, TotpCodes.wrong(SECRET, NOW)))
        .isEqualTo(new LoginResult.LoggedIn(me, 0));
    verify(mapper, never()).findOtp(any());
  }

  @Test
  @DisplayName("[MEM-13] 비밀번호가 틀리면 맞는 인증번호를 보내도 불일치 결과다")
  void wrongPasswordBeforeOtp() {
    stub(MemberType.ADMIN, true, null);

    assertThat(service.settle(stubbed(), false, TotpCodes.at(SECRET, NOW)))
        .isEqualTo(new LoginResult.BadCredentials());
    verify(mapper, never()).findOtp(any());
  }

  private static MemberOtp stored(byte[] secret) {
    return new MemberOtp(ID, "admin@farm.com", secret, null, null);
  }

  private boolean otpLocked() {
    return limiter.isLocked(Kind.OTP, String.valueOf(ID), null);
  }

  private void recordOtpFailures(int count) {
    for (int i = 0; i < count; i++) {
      limiter.record(Kind.OTP, String.valueOf(ID), null, false);
    }
  }

  private Member stubbed() {
    return member;
  }

  private void stub(MemberType type, boolean otpEnabled, Long lastStep) {
    member = new Member();
    ReflectionTestUtils.setField(member, "id", ID);
    ReflectionTestUtils.setField(member, "password", "hash");
    ReflectionTestUtils.setField(member, "status", MemberStatus.ACTIVE);
    ReflectionTestUtils.setField(member, "memberType", type);
    ReflectionTestUtils.setField(member, "otpEnabled", otpEnabled);
    when(mapper.findByIdForUpdate(ID)).thenReturn(member);
    when(mapper.findById(ID)).thenReturn(member);
    when(mapper.findOtp(ID))
        .thenReturn(new MemberOtp(ID, "admin@farm.com", SECRET, null, lastStep));
  }
}
