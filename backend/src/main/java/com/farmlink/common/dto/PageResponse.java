package com.farmlink.common.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.function.LongSupplier;

public record PageResponse<T>(
    @Schema(requiredMode = REQUIRED) List<T> content,
    @Schema(requiredMode = REQUIRED) int page,
    @Schema(requiredMode = REQUIRED) int size,
    @Schema(requiredMode = REQUIRED) long totalElements,
    @Schema(requiredMode = REQUIRED) int totalPages) {

  public static <T> PageResponse<T> of(
      List<T> content, PageRequest request, LongSupplier countQuery) {
    long totalElements = totalElements(content, request, countQuery);
    int totalPages = (int) ((totalElements + request.size() - 1) / request.size());
    return new PageResponse<>(content, request.page(), request.size(), totalElements, totalPages);
  }

  private static long totalElements(List<?> content, PageRequest request, LongSupplier countQuery) {
    boolean partial = content.size() < request.size();
    boolean firstOrNonEmpty = request.page() == 0 || !content.isEmpty();
    if (partial && firstOrNonEmpty) {
      return request.offset() + content.size();
    }
    return countQuery.getAsLong();
  }
}
