package com.farmlink.common.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record PageRequest(
    @Min(value = 0, message = "페이지 번호는 0 이상으로 입력해 주세요.") Integer page,
    @Min(value = 1, message = "페이지 크기는 1~100 사이로 입력해 주세요.")
        @Max(value = 100, message = "페이지 크기는 1~100 사이로 입력해 주세요.")
        Integer size) {

  public static final int DEFAULT_SIZE = 20;

  public PageRequest {
    if (page == null) page = 0;
    if (size == null) size = DEFAULT_SIZE;
  }

  public long offset() {
    return (long) page * size;
  }
}
