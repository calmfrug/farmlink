package com.farmlink.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.support.OtpSecrets;
import com.farmlink.support.PasswordAttempts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class LoginTemporaryPasswordServiceTest {

  private static final long ID = 7L;
  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 2, 12, 4, 5);

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final LoginAttemptService service =
      new LoginAttemptService(
          mapper, memberService, PasswordAttempts.limiter(FIXED), OtpSecrets.cipher(), FIXED);

  @Test
  @DisplayName("[MEM-11] 임시 비밀번호 만료 시각이 고정 시계의 지금과 같으면 만료 결과다")
  void expiresAtNow() {
    Member member = stub(MemberStatus.ACTIVE, NOW);

    assertThat(service.settle(member, true, null)).isEqualTo(new LoginResult.PasswordExpired());
  }

  @Test
  @DisplayName("[MEM-11] 임시 비밀번호 만료 시각이 고정 시계보다 1초 뒤면 로그인된다")
  void validUntilExpiry() {
    Member member = stub(MemberStatus.ACTIVE, NOW.plusSeconds(1));
    MemberMe me = mock(MemberMe.class);
    when(memberService.toMemberMe(any())).thenReturn(me);

    assertThat(service.settle(member, true, null)).isEqualTo(new LoginResult.LoggedIn(me, 0));
  }

  @Test
  @DisplayName("[MEM-11] 만료된 임시 비밀번호라도 비밀번호가 틀리면 만료를 알리지 않고 불일치 결과다")
  void wrongPasswordHidesExpiry() {
    Member member = stub(MemberStatus.ACTIVE, NOW.minusDays(1));

    assertThat(service.settle(member, false, null)).isEqualTo(new LoginResult.BadCredentials());
  }

  @Test
  @DisplayName("[MEM-11] 정지 회원의 만료된 임시 비밀번호는 정지 결과가 먼저다")
  void suspendedBeforeExpiry() {
    Member member = stub(MemberStatus.SUSPENDED, NOW.minusDays(1));

    assertThat(service.settle(member, true, null)).isEqualTo(new LoginResult.Suspended());
  }

  private Member stub(MemberStatus status, LocalDateTime expiresAt) {
    Member member = new Member();
    ReflectionTestUtils.setField(member, "id", ID);
    ReflectionTestUtils.setField(member, "password", "hash");
    ReflectionTestUtils.setField(member, "status", status);
    ReflectionTestUtils.setField(member, "passwordChangeRequired", true);
    ReflectionTestUtils.setField(member, "temporaryPasswordExpiresAt", expiresAt);
    when(mapper.findByIdForUpdate(ID)).thenReturn(member);
    when(mapper.findById(ID)).thenReturn(member);
    return member;
  }
}
