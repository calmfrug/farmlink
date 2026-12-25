package com.farmlink.member.service;

import com.farmlink.member.LoginLockProperties;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class PasswordAttemptLimiter {

  public enum Kind {
    LOGIN,
    CURRENT_PASSWORD,
    OTP
  }

  public record LockStatus(int failCount, LocalDateTime lockedUntil) {}

  private record Key(Kind kind, String subject, String ip) {}

  private static final class Attempts {
    private int failures;
    private LocalDateTime lastFailureAt;
    private LocalDateTime lockedUntil;
  }

  private final Clock clock;
  private final LoginLockProperties properties;
  private final Map<Key, Attempts> attempts = new HashMap<>();
  private LocalDateTime nextSweepAt = LocalDateTime.MIN;

  public PasswordAttemptLimiter(Clock clock, LoginLockProperties properties) {
    this.clock = clock;
    this.properties = properties;
  }

  public synchronized boolean isLocked(Kind kind, String subject, String ip) {
    LocalDateTime now = now();
    sweep(now);
    Attempts current = current(new Key(kind, subject, ip), now);
    return current != null && current.lockedUntil != null;
  }

  public synchronized boolean record(Kind kind, String subject, String ip, boolean success) {
    LocalDateTime now = now();
    sweep(now);
    Key key = new Key(kind, subject, ip);
    Attempts current = current(key, now);
    if (current != null && current.lockedUntil != null) {
      return false;
    }
    if (success) {
      attempts.remove(key);
      return true;
    }
    Attempts next = current == null ? new Attempts() : current;
    next.failures++;
    next.lastFailureAt = now;
    if (next.failures >= properties.maxFailures()) {
      next.lockedUntil = now.plus(properties.duration());
    }
    attempts.put(key, next);
    return true;
  }

  public synchronized void clear(String email, Long memberId) {
    String memberSubject = String.valueOf(memberId);
    attempts
        .keySet()
        .removeIf(key ->
            (key.kind() == Kind.LOGIN && key.subject().equals(email))
                || (key.kind() != Kind.LOGIN && key.subject().equals(memberSubject)));
  }

  public LockStatus loginStatus(String email) {
    return loginStatuses(Collections.singletonList(email)).get(email);
  }

  public synchronized LockStatus otpStatus(Long memberId) {
    Attempts value = current(new Key(Kind.OTP, String.valueOf(memberId), null), now());
    LockStatus none = new LockStatus(0, null);
    return value == null ? none : merge(none, value);
  }

  public synchronized Map<String, LockStatus> loginStatuses(Collection<String> emails) {
    LocalDateTime now = now();
    Map<String, LockStatus> statuses = new HashMap<>();
    for (String email : emails) {
      statuses.put(email, new LockStatus(0, null));
    }
    for (Map.Entry<Key, Attempts> entry : attempts.entrySet()) {
      Key key = entry.getKey();
      Attempts value = entry.getValue();
      LockStatus status = statuses.get(key.subject());
      if (key.kind() != Kind.LOGIN || status == null || isStale(value, now)) {
        continue;
      }
      statuses.put(key.subject(), merge(status, value));
    }
    return statuses;
  }

  private static LockStatus merge(LockStatus status, Attempts value) {
    if (value.lockedUntil == null) {
      return new LockStatus(Math.max(status.failCount(), value.failures), status.lockedUntil());
    }
    if (status.lockedUntil() != null && !value.lockedUntil.isAfter(status.lockedUntil())) {
      return status;
    }
    return new LockStatus(status.failCount(), value.lockedUntil);
  }

  private Attempts current(Key key, LocalDateTime now) {
    Attempts value = attempts.get(key);
    if (value != null && isStale(value, now)) {
      attempts.remove(key);
      return null;
    }
    return value;
  }

  private boolean isStale(Attempts value, LocalDateTime now) {
    if (value.lockedUntil != null) {
      return !value.lockedUntil.isAfter(now);
    }
    return !value.lastFailureAt.plus(properties.duration()).isAfter(now);
  }

  private void sweep(LocalDateTime now) {
    if (now.isBefore(nextSweepAt)) {
      return;
    }
    attempts.values().removeIf(value -> isStale(value, now));
    nextSweepAt = now.plus(properties.duration());
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }
}
