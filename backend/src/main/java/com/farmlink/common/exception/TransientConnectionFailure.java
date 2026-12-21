package com.farmlink.common.exception;

import java.sql.SQLTransientConnectionException;

final class TransientConnectionFailure {

  private TransientConnectionFailure() {}

  static boolean matches(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof SQLTransientConnectionException) return true;
    }
    return false;
  }
}
