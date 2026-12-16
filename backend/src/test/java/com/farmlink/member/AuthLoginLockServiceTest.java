package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.dto.LoginRequest;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.AuthService;
import com.farmlink.member.service.LoginAttemptRecorder;
import com.farmlink.member.service.MemberService;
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
  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 2, 12, 4, 5);

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final PasswordEncoder encoder = mock(PasswordEncoder.class);
  private final LoginAttemptRecorder recorder =
      new LoginAttemptRecorder(mapper, new LoginLockProperties(5, Duration.ofMinutes(10)), FIXED);
  private final AuthService service =
      new AuthService(mapper, memberService, encoder, recorder, FIXED);

  @Test
  @DisplayName("[MEM-09] 잠금 시간이 지난 회원이 올바른 비밀번호로 로그인하면 성공하고 login_fail_count를 0으로 한다")
  void expiredLockThenCorrectPassword() {
    Member member = member(0, NOW.minusSeconds(1));
    stubFound(member, true);

    service.login(new LoginRequest("a@farm.com", "farm1234"));

    verify(mapper).updateLoginFailCount(ID, 0);
  }

  @Test
  @DisplayName("[MEM-09] 잠금 시간이 지난 회원이 틀린 비밀번호로 로그인하면 401이고 login_fail_count가 1이다")
  void expiredLockThenWrongPassword() {
    Member member = member(0, NOW.minusSeconds(1));
    stubFound(member, false);

    assertThatThrownBy(() -> service.login(new LoginRequest("a@farm.com", "wrong1234")))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));

    verify(mapper).updateLoginFailCount(ID, 1);
    verify(mapper, never()).startLoginLock(any(), any());
  }

  @Test
  @DisplayName("[MEM-09] 잠금 중인 회원이 로그인하면 비밀번호와 상관없이 423이고 갱신하지 않는다")
  void lockedMember() {
    stubFound(member(0, NOW.plusSeconds(1)), true);

    assertThatThrownBy(() -> service.login(new LoginRequest("a@farm.com", "farm1234")))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.LOGIN_LOCKED));

    verify(mapper, never()).updateLoginFailCount(any(), anyInt());
    verify(mapper, never()).startLoginLock(any(), any());
    verify(mapper, never()).findByIdForUpdate(any());
  }

  @Test
  @DisplayName("[MEM-09] 설정값 횟수째 실패하면 잠금 시각을 지금 + 잠금 시간으로 기록하고 401이다")
  void lockedUntilIsNowPlusDuration() {
    Member member = member(4, null);
    when(mapper.findByIdForUpdate(ID)).thenReturn(member);

    assertThatThrownBy(() -> recorder.record(ID, false))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));

    verify(mapper).startLoginLock(ID, NOW.plusMinutes(10));
  }

  private void stubFound(Member member, boolean passwordMatches) {
    when(mapper.findByEmail("a@farm.com")).thenReturn(member);
    when(mapper.findByIdForUpdate(ID)).thenReturn(member);
    when(encoder.matches(anyString(), any())).thenReturn(passwordMatches);
  }

  private static Member member(int failCount, LocalDateTime lockedUntil) {
    Member member = new Member();
    ReflectionTestUtils.setField(member, "id", ID);
    ReflectionTestUtils.setField(member, "password", "hash");
    ReflectionTestUtils.setField(member, "status", MemberStatus.ACTIVE);
    ReflectionTestUtils.setField(member, "loginFailCount", failCount);
    ReflectionTestUtils.setField(member, "loginLockedUntil", lockedUntil);
    return member;
  }
}
