package com.farmlink.common.sql;

import java.util.Collection;

public final class LockedRows {

  private LockedRows() {}

  public static void requireAll(Collection<?> ids, int updated) {
    if (ids.size() != updated) {
      throw new IllegalStateException("잠근 행 %d개 중 %d개만 바뀌었다".formatted(ids.size(), updated));
    }
  }
}
