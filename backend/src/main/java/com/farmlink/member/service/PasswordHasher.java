package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.PasswordHashProperties;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class PasswordHasher {

  private final PasswordEncoder encoder;
  private final Semaphore entries;
  private final Semaphore running;
  private final long maxWaitMillis;

  public PasswordHasher(PasswordEncoder encoder, PasswordHashProperties properties) {
    this.encoder = encoder;
    this.entries = new Semaphore(properties.maxConcurrent() + properties.maxWaiting());
    this.running = new Semaphore(properties.maxConcurrent(), true);
    this.maxWaitMillis = properties.maxWait().toMillis();
  }

  public String encode(String rawPassword) {
    return limited(() -> encoder.encode(rawPassword));
  }

  public boolean matches(String rawPassword, String hash) {
    return limited(() -> encoder.matches(rawPassword, hash));
  }

  private <T> T limited(Supplier<T> hashing) {
    if (!entries.tryAcquire()) {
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
      entries.release();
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
