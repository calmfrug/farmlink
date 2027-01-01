package com.farmlink.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.PasswordHashProperties;
import com.farmlink.member.PasswordHashProperties.Seats;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.dto.AdminMemberCreateRequest;
import com.farmlink.member.dto.ChangePasswordRequest;
import com.farmlink.member.dto.LoginRequest;
import com.farmlink.member.dto.SignupRequest;
import com.farmlink.member.dto.WithdrawRequest;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.PasswordHasher.Lane;
import com.farmlink.support.PasswordAttempts;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordHashLaneServiceTest {

  private static final long MEMBER_ID = 7L;
  private static final long ADMIN_ID = 1L;
  private static final String EMAIL = "a@farm.com";
  private static final String IP = "10.0.0.1";
  private static final String PASSWORD = "farm1234";
  private static final String HELD = "held-hash";

  enum Path {
    LOGIN(Lane.LOGIN),
    LOGIN_WITH_UNKNOWN_EMAIL(Lane.LOGIN),
    SIGNUP(Lane.SIGNUP),
    PASSWORD_CHANGE(Lane.SIGNED_IN),
    WITHDRAW(Lane.SIGNED_IN),
    ADMIN_CREATE(Lane.SIGNED_IN),
    TEMPORARY_PASSWORD(Lane.SIGNED_IN);

    private final Lane lane;

    Path(Lane lane) {
      this.lane = lane;
    }
  }

  private final HoldingEncoder encoder = new HoldingEncoder();
  private final ExecutorService pool = Executors.newCachedThreadPool();
  private final PasswordHasher hasher =
      new PasswordHasher(encoder, new PasswordHashProperties(3, new Seats(1, 1, 1), Duration.ZERO));
  private final MemberMapper mapper = mock(MemberMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final AuthService authService =
      new AuthService(mapper, mock(LoginAttemptService.class), hasher, PasswordAttempts.limiter());
  private final MemberAccountService accountService =
      new MemberAccountService(
          memberService,
          mock(MemberAdminService.class),
          hasher,
          mock(SignupLimiter.class),
          PasswordAttempts.limiter());

  @AfterEach
  void stop() {
    encoder.release.countDown();
    pool.shutdownNow();
  }

  @ParameterizedTest
  @EnumSource(Path.class)
  @DisplayName("[MEM-02] 자기 종류의 자리가 가득 차면 503 SERVICE_UNAVAILABLE이고 해시를 계산하지 않는다")
  void rejectedWhenOwnLaneIsFull(Path path) throws Exception {
    stubMember();
    fill(path.lane);
    int before = encoder.calls.get();

    assertThatThrownBy(() -> call(path))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));

    assertThat(encoder.calls.get()).isEqualTo(before);
  }

  @ParameterizedTest
  @EnumSource(Path.class)
  @DisplayName("[MEM-02] 다른 두 종류의 자리가 가득 차도 자기 종류의 자리로 해시를 계산한다")
  void hashesWhenOtherLanesAreFull(Path path) throws Exception {
    stubMember();
    for (Lane other : Lane.values()) {
      if (other != path.lane) {
        fill(other);
      }
    }
    int before = encoder.calls.get();

    call(path);

    assertThat(encoder.calls.get()).isGreaterThan(before);
  }

  private void call(Path path) {
    switch (path) {
      case LOGIN -> authService.login(new LoginRequest(EMAIL, PASSWORD, null), IP);
      case LOGIN_WITH_UNKNOWN_EMAIL ->
          authService.login(new LoginRequest("nobody@farm.com", PASSWORD, null), IP);
      case SIGNUP ->
          accountService.signup(
              new SignupRequest("new@farm.com", PASSWORD, "김농부", "010-1234-5678", null, true, true),
              IP);
      case PASSWORD_CHANGE ->
          accountService.checkPasswordChange(
              MEMBER_ID, new ChangePasswordRequest(PASSWORD, "newfarm5678"), IP);
      case WITHDRAW -> accountService.withdraw(MEMBER_ID, new WithdrawRequest(PASSWORD), IP);
      case ADMIN_CREATE ->
          accountService.createByAdmin(
              new AdminMemberCreateRequest(
                  "made@farm.com",
                  PASSWORD,
                  "김농부",
                  "010-1234-5678",
                  null,
                  MemberType.USER,
                  "전화로 요청"),
              ADMIN_ID);
      case TEMPORARY_PASSWORD ->
          accountService.issueTemporaryPassword(MEMBER_ID, new ReasonRequest("전화로 요청"), ADMIN_ID);
    }
  }

  private void stubMember() {
    Member member = mock(Member.class);
    when(member.getStatus()).thenReturn(MemberStatus.ACTIVE);
    when(member.getEmail()).thenReturn(EMAIL);
    when(member.getPassword()).thenReturn("hash");
    when(mapper.findByEmail(EMAIL)).thenReturn(member);
    when(memberService.getActivePasswordHash(MEMBER_ID)).thenReturn("hash");
  }

  private void fill(Lane lane) throws InterruptedException {
    pool.submit(() -> hasher.encode(lane, HELD));
    assertThat(encoder.held.tryAcquire(2, TimeUnit.SECONDS)).isTrue();
  }

  private static class HoldingEncoder implements PasswordEncoder {

    private final CountDownLatch release = new CountDownLatch(1);
    private final Semaphore held = new Semaphore(0);
    private final AtomicInteger calls = new AtomicInteger();

    @Override
    public String encode(CharSequence rawPassword) {
      run(rawPassword);
      return "hash";
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
      run(rawPassword);
      return true;
    }

    private void run(CharSequence rawPassword) {
      if (!HELD.contentEquals(rawPassword)) {
        calls.incrementAndGet();
        return;
      }
      held.release();
      try {
        release.await();
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
    }
  }
}
