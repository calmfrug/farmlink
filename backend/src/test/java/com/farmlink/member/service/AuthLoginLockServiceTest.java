package com.farmlink.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.member.PasswordHashProperties;
import com.farmlink.member.PasswordHashProperties.Seats;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberOtp;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.domain.TotpCodes;
import com.farmlink.member.dto.LoginRequest;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.PasswordAttemptLimiter.Kind;
import com.farmlink.support.OtpSecrets;
import com.farmlink.support.PasswordAttempts;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class AuthLoginLockServiceTest {

  private static final long ID = 7L;
  private static final String EMAIL = "a@farm.com";
  private static final String IP = "10.0.0.1";
  private static final String OTHER_IP = "10.0.0.2";
  private static final byte[] SECRET = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final PasswordEncoder encoder = mock(PasswordEncoder.class);
  private final PasswordAttemptLimiter limiter = PasswordAttempts.limiter(FIXED);
  private final AuthService service =
      new AuthService(
          mapper,
          new LoginAttemptService(mapper, memberService, limiter, OtpSecrets.cipher(), FIXED),
          new PasswordHasher(
              encoder, new PasswordHashProperties(1, new Seats(1, 1, 1), Duration.ZERO)),
          limiter);

  @Test
  @DisplayName("[MEM-09] 다른 IP에서 설정값 횟수만큼 실패해도 이 IP에서 올바른 비밀번호로 로그인하면 성공한다")
  void otherIpFailuresDoNotLock() {
    stubFound(member(MemberStatus.ACTIVE), true);
    MemberMe me = mock(MemberMe.class);
    when(memberService.toMemberMe(any())).thenReturn(me);
    failTimes(OTHER_IP, PasswordAttempts.MAX_FAILURES);

    assertThat(service.login(new LoginRequest(EMAIL, "farm1234", null), IP))
        .isEqualTo(new LoginResult.LoggedIn(me, 0));
  }

  @Test
  @DisplayName("[MEM-09] 이 IP에서 잠긴 이메일의 로그인은 회원을 읽거나 비밀번호를 계산하지 않고 423이다")
  void lockedSkipsLookupAndHash() {
    failTimes(IP, PasswordAttempts.MAX_FAILURES);

    assertThat(service.login(new LoginRequest(EMAIL, "farm1234", null), IP))
        .isEqualTo(new LoginResult.Locked());

    verify(mapper, never()).findByEmail(any());
    verify(encoder, never()).matches(any(), any());
  }

  @Test
  @DisplayName("[MEM-09] 없는 이메일도 설정값 횟수만큼 실패하면 다음 로그인은 423이다")
  void unknownEmailLocksToo() {
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
      assertThat(service.login(new LoginRequest("none@farm.com", "wrong1234", null), IP))
          .isEqualTo(new LoginResult.BadCredentials());
    }

    assertThat(service.login(new LoginRequest("none@farm.com", "wrong1234", null), IP))
        .isEqualTo(new LoginResult.Locked());
  }

  @Test
  @DisplayName("[MEM-09] 비밀번호를 계산하는 사이 같은 이메일과 IP가 잠기면 비밀번호가 맞아도 423이다")
  void lockedWhileHashing() {
    Member member = member(MemberStatus.ACTIVE);
    when(mapper.findByEmail(EMAIL)).thenReturn(member);
    when(mapper.findByIdForUpdate(ID)).thenReturn(member);
    when(encoder.matches(anyString(), eq("hash")))
        .thenAnswer(invocation -> {
          for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
            limiter.record(Kind.LOGIN, EMAIL, IP, false);
          }
          return true;
        });

    assertThat(service.login(new LoginRequest(EMAIL, "farm1234", null), IP))
        .isEqualTo(new LoginResult.Locked());
  }

  @Test
  @DisplayName("[MEM-09] 정지 회원이 올바른 비밀번호로 로그인하면 403 결과이고 그 IP의 실패 횟수를 지운다")
  void suspendedResetsFailures() {
    stubFound(member(MemberStatus.SUSPENDED), true);
    failTimes(IP, PasswordAttempts.MAX_FAILURES - 1);

    assertThat(service.login(new LoginRequest(EMAIL, "farm1234", null), IP))
        .isEqualTo(new LoginResult.Suspended());

    assertThat(limiter.loginStatus(EMAIL).failCount()).isZero();
  }

  @Test
  @DisplayName("[MEM-11] 만료된 임시 비밀번호가 맞으면 만료 결과이고 실패로 세지 않고 그 IP의 실패 횟수를 지운다")
  void expiredTemporaryPasswordResetsFailures() {
    Member member = member(MemberStatus.ACTIVE);
    ReflectionTestUtils.setField(
        member, "temporaryPasswordExpiresAt", LocalDateTime.of(2030, 1, 2, 12, 0));
    stubFound(member, true);
    failTimes(IP, PasswordAttempts.MAX_FAILURES - 1);

    assertThat(service.login(new LoginRequest(EMAIL, "farm1234", null), IP))
        .isEqualTo(new LoginResult.PasswordExpired());

    assertThat(limiter.loginStatus(EMAIL).failCount()).isZero();
  }

  @Test
  @DisplayName("[MEM-13] 인증 앱을 등록한 관리자가 인증번호 없이 로그인하면 그 IP의 실패 횟수를 올리지도 지우지도 않는다")
  void otpRequiredKeepsFailures() {
    stubFound(otpAdmin(), true);
    failTimes(IP, PasswordAttempts.MAX_FAILURES - 1);

    assertThat(service.login(new LoginRequest(EMAIL, "farm1234", null), IP))
        .isEqualTo(new LoginResult.OtpRequired());

    assertThat(limiter.loginStatus(EMAIL).failCount()).isEqualTo(PasswordAttempts.MAX_FAILURES - 1);
  }

  @Test
  @DisplayName("[MEM-13] 관리자의 인증번호가 틀리면 그 이메일과 IP의 로그인 실패로도 센다")
  void otpInvalidCountsAsLoginFailure() {
    stubFound(otpAdmin(), true);
    when(mapper.findOtp(ID)).thenReturn(new MemberOtp(ID, EMAIL, SECRET, null, null));
    String wrong = TotpCodes.wrong(SECRET, FIXED.instant().getEpochSecond());

    assertThat(service.login(new LoginRequest(EMAIL, "farm1234", wrong), IP))
        .isEqualTo(new LoginResult.OtpInvalid());

    assertThat(limiter.loginStatus(EMAIL).failCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("[MEM-13] 인증번호 실패로 잠긴 관리자는 그 IP의 로그인 실패 횟수를 지우지 않고 423이다")
  void otpLockKeepsLoginFailures() {
    stubFound(otpAdmin(), true);
    failTimes(IP, 2);
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
      limiter.record(Kind.OTP, String.valueOf(ID), null, false);
    }

    assertThat(service.login(new LoginRequest(EMAIL, "farm1234", "123456"), IP))
        .isEqualTo(new LoginResult.Locked());

    assertThat(limiter.loginStatus(EMAIL).failCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("[MEM-09] 비밀번호가 맞으면 로그인 판정은 FOR UPDATE 재조회를 거친다")
  void successRereadsForUpdate() {
    stubFound(member(MemberStatus.ACTIVE), true);
    when(memberService.toMemberMe(any())).thenReturn(mock(MemberMe.class));

    service.login(new LoginRequest(EMAIL, "farm1234", null), IP);

    verify(mapper).findByIdForUpdate(ID);
  }

  private void failTimes(String ip, int times) {
    for (int i = 0; i < times; i++) {
      limiter.record(Kind.LOGIN, EMAIL, ip, false);
    }
  }

  private void stubFound(Member member, boolean passwordMatches) {
    when(mapper.findByEmail(EMAIL)).thenReturn(member);
    when(mapper.findByIdForUpdate(ID)).thenReturn(member);
    when(mapper.findById(ID)).thenReturn(member);
    when(encoder.matches(anyString(), eq("hash"))).thenReturn(passwordMatches);
  }

  private static Member otpAdmin() {
    Member member = member(MemberStatus.ACTIVE);
    ReflectionTestUtils.setField(member, "memberType", MemberType.ADMIN);
    ReflectionTestUtils.setField(member, "otpEnabled", true);
    return member;
  }

  private static Member member(MemberStatus status) {
    Member member = new Member();
    ReflectionTestUtils.setField(member, "id", ID);
    ReflectionTestUtils.setField(member, "email", EMAIL);
    ReflectionTestUtils.setField(member, "password", "hash");
    ReflectionTestUtils.setField(member, "status", status);
    return member;
  }
}
