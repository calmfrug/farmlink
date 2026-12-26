package com.farmlink.common.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record CountedCursorPage<T>(
    @Schema(requiredMode = REQUIRED) List<T> content,
    @Schema(nullable = true) String nextCursor,
    @Schema(nullable = true) Long totalElements,
    @Schema(nullable = true) Boolean totalCapped) {

  public static final int TOTAL_MAX = 1000;

  public static <T> CountedCursorPage<T> first(
      List<T> content, String nextCursor, long total, boolean partial) {
    return new CountedCursorPage<>(content, nextCursor, total, partial || total >= TOTAL_MAX);
  }

  public static <T> CountedCursorPage<T> next(List<T> content, String nextCursor) {
    return new CountedCursorPage<>(content, nextCursor, null, null);
  }
}
