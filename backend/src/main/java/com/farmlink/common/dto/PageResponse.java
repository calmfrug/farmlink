package com.farmlink.common.dto;

import java.util.List;
import java.util.function.LongSupplier;

public record PageResponse<T>(
    List<T> content, int page, int size, long totalElements, int totalPages) {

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
