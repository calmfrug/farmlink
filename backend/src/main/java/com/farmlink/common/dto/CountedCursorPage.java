package com.farmlink.common.dto;

import java.util.List;

public record CountedCursorPage<T>(
    List<T> content, String nextCursor, Long totalElements, Boolean totalCapped) {

  public static final int TOTAL_MAX = 1000;

  public static <T> CountedCursorPage<T> first(
      List<T> content, String nextCursor, long total, boolean partial) {
    return new CountedCursorPage<>(content, nextCursor, total, partial || total >= TOTAL_MAX);
  }

  public static <T> CountedCursorPage<T> next(List<T> content, String nextCursor) {
    return new CountedCursorPage<>(content, nextCursor, null, null);
  }
}
