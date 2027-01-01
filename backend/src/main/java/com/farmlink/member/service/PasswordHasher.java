package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.PasswordHashProperties;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class PasswordHasher {

  public enum Lane {
    LOGIN,
    SIGNUP,
    SIGNED_IN
  }

  private final PasswordEncoder encoder;
  private final Map<Lane, Semaphore> entries = new EnumMap<>(Lane.class);
  private final Semaphore running;
  private final long maxWaitMillis;

  public PasswordHasher(PasswordEncoder encoder, PasswordHashProperties properties) {
    this.encoder = encoder;
    entries.put(Lane.LOGIN, new Semaphore(properties.seats().login()));
    entries.put(Lane.SIGNUP, new Semaphore(properties.seats().signup()));
    entries.put(Lane.SIGNED_IN, new Semaphore(properties.seats().signedIn()));
    this.running = new Semaphore(properties.maxConcurrent(), true);
    this.maxWaitMillis = properties.maxWait().toMillis();
  }

  public String encode(Lane lane, String rawPassword) {
    return limited(lane, () -> encoder.encode(rawPassword));
  }

  public boolean matches(Lane lane, String rawPassword, String hash) {
    return limited(lane, () -> encoder.matches(rawPassword, hash));
  }

  private <T> T limited(Lane lane, Supplier<T> hashing) {
    Semaphore seats = entries.get(lane);
    if (!seats.tryAcquire()) {
      throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
    }
    try {
      awaitTurn();
      try {
        return hashing.get();
      } finally {
        running.release();
      }
    } finally {
      seats.release();
    }
  }

  private void awaitTurn() {
    try {
      if (!running.tryAcquire(maxWaitMillis, TimeUnit.MILLISECONDS)) {
        throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
    }
  }
}
