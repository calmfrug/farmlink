package com.farmlink.support;

import com.farmlink.member.LoginLockProperties;
import com.farmlink.member.service.PasswordAttemptLimiter;
import java.time.Clock;
import java.time.Duration;

public final class PasswordAttempts {

  public static final int MAX_FAILURES = 5;

  private PasswordAttempts() {}

  public static PasswordAttemptLimiter limiter(Clock clock) {
    return new PasswordAttemptLimiter(
        clock, new LoginLockProperties(MAX_FAILURES, Duration.ofMinutes(10)));
  }

  public static PasswordAttemptLimiter limiter() {
    return limiter(Clock.systemUTC());
  }
}
