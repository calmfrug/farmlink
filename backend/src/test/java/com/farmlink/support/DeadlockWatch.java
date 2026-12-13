package com.farmlink.support;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.springframework.dao.PessimisticLockingFailureException;

public final class DeadlockWatch {

  private static final ConcurrentLinkedQueue<String> SEEN = new ConcurrentLinkedQueue<>();

  private DeadlockWatch() {}

  public static void recordResponse(int status, String body) {
    if (status == 409 && body != null && body.contains("\"CONFLICT_RETRY\"")) {
      SEEN.add("409 CONFLICT_RETRY 응답");
    }
  }

  public static String outcome(Callable<?> call) {
    try {
      call.call();
      return "OK";
    } catch (Exception e) {
      record(e);
      return e.getClass().getSimpleName() + ": " + e.getMessage();
    }
  }

  public static void record(Throwable error) {
    for (Throwable t = error; t != null; t = t.getCause()) {
      if (t instanceof PessimisticLockingFailureException) {
        SEEN.add(t.getClass().getSimpleName() + " 예외");
        return;
      }
    }
  }

  public static void clear() {
    SEEN.clear();
  }

  public static void failIfAny() {
    List<String> found = List.copyOf(SEEN);
    SEEN.clear();
    if (!found.isEmpty()) {
      throw new AssertionError("교착 또는 잠금 대기 초과가 섞였다(업무 409가 아니다). 잠금 순서를 확인해 주세요: " + found);
    }
  }
}
