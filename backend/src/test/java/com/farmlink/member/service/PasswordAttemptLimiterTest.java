package com.farmlink.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

import com.farmlink.member.service.PasswordAttemptLimiter.Kind;
import com.farmlink.member.service.PasswordAttemptLimiter.LockStatus;
import com.farmlink.support.PasswordAttempts;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PasswordAttemptLimiterTest {

  private static final ZoneId KST = ZoneId.of("Asia/Seoul");
  private static final Instant START = Instant.parse("2030-01-02T03:04:05Z");
  private static final LocalDateTime START_KST = LocalDateTime.of(2030, 1, 2, 12, 4, 5);
  private static final String EMAIL = "a@farm.com";
  private static final String IP = "10.0.0.1";

  private final Clock clock = spy(Clock.fixed(START, KST));
  private final PasswordAttemptLimiter limiter = PasswordAttempts.limiter(clock);

  @Test
  @DisplayName("[MEM-09] 설정값 횟수째 실패하면 지금부터 잠금 시간 동안 잠기고 그 뒤에 풀린다")
  void locksForDuration() {
    fail(PasswordAttempts.MAX_FAILURES - 1);
    assertThat(limiter.isLocked(Kind.LOGIN, EMAIL, IP)).isFalse();

    fail(1);

    assertThat(limiter.isLocked(Kind.LOGIN, EMAIL, IP)).isTrue();
    assertThat(limiter.loginStatus(EMAIL)).isEqualTo(new LockStatus(0, START_KST.plusMinutes(10)));
    advance(Duration.ofMinutes(10));
    assertThat(limiter.isLocked(Kind.LOGIN, EMAIL, IP)).isFalse();
  }

  @Test
  @DisplayName("[MEM-09] 잠금 중 실패는 기록하지 않아 잠금 해제 시각이 늘지 않는다")
  void lockedFailureNotRecorded() {
    fail(PasswordAttempts.MAX_FAILURES);
    advance(Duration.ofMinutes(5));

    assertThat(limiter.record(Kind.LOGIN, EMAIL, IP, false)).isFalse();

    assertThat(limiter.loginStatus(EMAIL).lockedUntil()).isEqualTo(START_KST.plusMinutes(10));
  }

  @Test
  @DisplayName("[MEM-09] 잠금이 풀린 뒤에는 실패 횟수를 0부터 다시 센다")
  void countsFromZeroAfterLock() {
    fail(PasswordAttempts.MAX_FAILURES);
    advance(Duration.ofMinutes(10));

    fail(1);

    assertThat(limiter.loginStatus(EMAIL)).isEqualTo(new LockStatus(1, null));
  }

  @Test
  @DisplayName("[MEM-09] 마지막 실패 뒤 잠금 시간 동안 실패가 없으면 그 전 실패를 잊는다")
  void forgetsOldFailures() {
    fail(PasswordAttempts.MAX_FAILURES - 1);
    advance(Duration.ofMinutes(10));

    fail(1);

    assertThat(limiter.isLocked(Kind.LOGIN, EMAIL, IP)).isFalse();
    assertThat(limiter.loginStatus(EMAIL).failCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("[MEM-09] 성공하면 그 이메일과 IP의 실패 횟수를 지운다")
  void successClears() {
    fail(PasswordAttempts.MAX_FAILURES - 1);

    assertThat(limiter.record(Kind.LOGIN, EMAIL, IP, true)).isTrue();

    fail(PasswordAttempts.MAX_FAILURES - 1);
    assertThat(limiter.isLocked(Kind.LOGIN, EMAIL, IP)).isFalse();
  }

  @Test
  @DisplayName("[MEM-09] 같은 이메일이어도 IP가 다르거나 종류가 다르면 따로 센다")
  void keysAreSeparate() {
    fail(PasswordAttempts.MAX_FAILURES);

    assertThat(limiter.isLocked(Kind.LOGIN, EMAIL, "10.0.0.2")).isFalse();
    assertThat(limiter.isLocked(Kind.LOGIN, "b@farm.com", IP)).isFalse();
    assertThat(limiter.isLocked(Kind.CURRENT_PASSWORD, EMAIL, IP)).isFalse();
  }

  @Test
  @DisplayName("[MEM-13] 인증번호 상태는 그 회원 id의 실패 횟수만 주고, 잠기면 0과 해제 시각이며 잠금 시간이 지나면 0과 null이다")
  void otpStatusOfMember() {
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES - 1; i++) {
      limiter.record(Kind.OTP, "7", null, false);
    }
    assertThat(limiter.otpStatus(7L)).isEqualTo(new LockStatus(4, null));
    assertThat(limiter.otpStatus(8L)).isEqualTo(new LockStatus(0, null));

    limiter.record(Kind.OTP, "7", null, false);

    assertThat(limiter.otpStatus(7L)).isEqualTo(new LockStatus(0, START_KST.plusMinutes(10)));
    advance(Duration.ofMinutes(10));
    assertThat(limiter.otpStatus(7L)).isEqualTo(new LockStatus(0, null));
  }

  @Test
  @DisplayName("[MEM-11] clear는 그 회원의 로그인 실패와 비밀번호 변경 실패를 지우고 다른 회원의 실패는 남긴다")
  void clearRemovesOnlyThatMember() {
    fail(PasswordAttempts.MAX_FAILURES);
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
      limiter.record(Kind.CURRENT_PASSWORD, "7", IP, false);
      limiter.record(Kind.LOGIN, "b@farm.com", IP, false);
    }

    limiter.clear(EMAIL, 7L);

    assertThat(limiter.isLocked(Kind.LOGIN, EMAIL, IP)).isFalse();
    assertThat(limiter.isLocked(Kind.CURRENT_PASSWORD, "7", IP)).isFalse();
    assertThat(limiter.isLocked(Kind.LOGIN, "b@farm.com", IP)).isTrue();
  }

  @Test
  @DisplayName("[MEM-06] loginStatus는 잠기지 않은 IP 중 가장 많은 실패 수와 잠긴 IP 중 가장 늦은 해제 시각을 준다")
  void loginStatusAcrossIps() {
    fail(PasswordAttempts.MAX_FAILURES);
    advance(Duration.ofMinutes(3));
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
      limiter.record(Kind.LOGIN, EMAIL, "10.0.0.2", false);
    }
    limiter.record(Kind.LOGIN, EMAIL, "10.0.0.3", false);
    limiter.record(Kind.LOGIN, EMAIL, "10.0.0.4", false);
    limiter.record(Kind.LOGIN, EMAIL, "10.0.0.4", false);

    assertThat(limiter.loginStatus(EMAIL)).isEqualTo(new LockStatus(2, START_KST.plusMinutes(13)));
  }

  @Test
  @DisplayName("[MEM-06] loginStatuses는 이메일마다 실패 수와 잠금 해제 시각을 주고 실패가 없는 이메일은 0과 null이다")
  void loginStatusesPerEmail() {
    fail(2);
    for (int i = 0; i < PasswordAttempts.MAX_FAILURES; i++) {
      limiter.record(Kind.LOGIN, "b@farm.com", IP, false);
    }

    assertThat(limiter.loginStatuses(List.of(EMAIL, "b@farm.com", "c@farm.com")))
        .containsExactlyInAnyOrderEntriesOf(
            Map.of(
                EMAIL,
                new LockStatus(2, null),
                "b@farm.com",
                new LockStatus(0, START_KST.plusMinutes(10)),
                "c@farm.com",
                new LockStatus(0, null)));
  }

  @Test
  @DisplayName("[MEM-09] 새 키로 실패 20건을 동시에 기록하면 설정값 횟수만큼만 기록되고 나머지는 잠금으로 거절된다")
  void concurrentRecordsLockOnce() throws Exception {
    int threads = 20;
    CountDownLatch start = new CountDownLatch(1);
    List<Future<Boolean>> futures = new ArrayList<>();
    try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
      for (int i = 0; i < threads; i++) {
        futures.add(
            executor.submit(() -> {
              start.await();
              return limiter.record(Kind.LOGIN, "race@farm.com", IP, false);
            }));
      }
      start.countDown();
      int recorded = 0;
      int refused = 0;
      for (Future<Boolean> future : futures) {
        if (future.get()) {
          recorded++;
        } else {
          refused++;
        }
      }

      assertThat(recorded).isEqualTo(PasswordAttempts.MAX_FAILURES);
      assertThat(refused).isEqualTo(threads - PasswordAttempts.MAX_FAILURES);
      assertThat(limiter.loginStatus("race@farm.com").lockedUntil())
          .isEqualTo(START_KST.plusMinutes(10));
    }
  }

  private void advance(Duration duration) {
    doReturn(clock.instant().plus(duration)).when(clock).instant();
  }

  private void fail(int times) {
    for (int i = 0; i < times; i++) {
      limiter.record(Kind.LOGIN, EMAIL, IP, false);
    }
  }
}
