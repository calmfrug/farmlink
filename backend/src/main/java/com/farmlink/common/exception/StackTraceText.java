package com.farmlink.common.exception;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

final class StackTraceText {

  private StackTraceText() {}

  static String withoutMessages(Throwable e) {
    StringBuilder text = new StringBuilder();
    Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    for (Throwable t = e; t != null && seen.add(t); t = t.getCause()) {
      if (t != e) text.append("\nCaused by: ");
      text.append(t.getClass().getName());
      for (StackTraceElement frame : t.getStackTrace()) text.append("\n\tat ").append(frame);
    }
    return text.toString();
  }
}
