package com.farmlink.common.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record CursorRequest(
    String cursor,
    @Min(value = 1, message = "페이지 크기는 1~100 사이로 입력하세요.")
        @Max(value = 100, message = "페이지 크기는 1~100 사이로 입력하세요.")
        Integer size) {

  public CursorRequest {
    if (cursor != null && cursor.isBlank()) cursor = null;
    if (size == null) size = PageRequest.DEFAULT_SIZE;
  }
}
