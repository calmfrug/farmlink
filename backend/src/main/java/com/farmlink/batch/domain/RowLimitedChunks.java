package com.farmlink.batch.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

public final class RowLimitedChunks {

  private RowLimitedChunks() {}

  public static <T> List<List<T>> split(List<T> targets, ToIntFunction<T> rowCount, int maxRows) {
    List<List<T>> chunks = new ArrayList<>();
    List<T> current = new ArrayList<>();
    int rows = 0;
    for (T target : targets) {
      int targetRows = rowCount.applyAsInt(target);
      if (!current.isEmpty() && rows + targetRows > maxRows) {
        chunks.add(List.copyOf(current));
        current = new ArrayList<>();
        rows = 0;
      }
      current.add(target);
      rows += targetRows;
    }
    if (!current.isEmpty()) {
      chunks.add(List.copyOf(current));
    }
    return chunks;
  }
}
