package com.farmlink.notification.domain;

import java.time.Duration;

public record PushResult(Outcome outcome, String error, Duration retryAfter) {

  public enum Outcome {
    SENT,
    GONE,
    REJECTED,
    RETRY
  }

  public static PushResult sent() {
    return new PushResult(Outcome.SENT, null, null);
  }

  public static PushResult gone() {
    return new PushResult(Outcome.GONE, null, null);
  }

  public static PushResult rejected(String error) {
    return new PushResult(Outcome.REJECTED, error, null);
  }

  public static PushResult retry(String error) {
    return retry(error, null);
  }

  public static PushResult retry(String error, Duration retryAfter) {
    return new PushResult(Outcome.RETRY, error, retryAfter);
  }
}
