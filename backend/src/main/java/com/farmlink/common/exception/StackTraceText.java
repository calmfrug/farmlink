package com.farmlink.common.exception;

final class StackTraceText {

  private StackTraceText() {}

  static String withoutMessages(Throwable e) {
    StringBuilder text = new StringBuilder();
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t != e) text.append("\nCaused by: ");
      text.append(t.getClass().getName());
      for (StackTraceElement frame : t.getStackTrace()) text.append("\n\tat ").append(frame);
    }
    return text.toString();
  }
}
