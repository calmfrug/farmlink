package com.farmlink.notification.domain;

public record PushResult(Outcome outcome, String error) {

  public enum Outcome {
    SENT,
    GONE,
    RETRY
  }

  public static PushResult sent() {
    return new PushResult(Outcome.SENT, null);
  }

  public static PushResult gone() {
    return new PushResult(Outcome.GONE, null);
  }

  public static PushResult retry(String error) {
    return new PushResult(Outcome.RETRY, error);
  }
}
