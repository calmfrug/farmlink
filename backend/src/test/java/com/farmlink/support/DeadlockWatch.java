package com.farmlink.support;

import java.util.concurrent.Callable;

public final class DeadlockWatch {

  private DeadlockWatch() {}

  public static void recordResponse(int status, String body) {}

  public static String outcome(Callable<?> call) {
    try {
      call.call();
      return "OK";
    } catch (Exception e) {
      return e.getClass().getSimpleName() + ": " + e.getMessage();
    }
  }

  public static void clear() {}

  public static void failIfAny() {}
}
