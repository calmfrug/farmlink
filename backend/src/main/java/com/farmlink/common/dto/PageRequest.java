package com.farmlink.common.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * 목록 쿼리 파라미터 page, size (PRD 6절). 컨트롤러가 `@Valid PageRequest`로 받는다(바인딩 후 검증). 범위 밖은 보정하지 않고 400
 * INVALID_INPUT이다. 값이 없으면 page 0, size 20이다.
 */
public record PageRequest(
    @Min(value = 0, message = "페이지 번호는 0 이상으로 입력하세요.") Integer page,
    @Min(value = 1, message = "페이지 크기는 1~100 사이로 입력하세요.")
        @Max(value = 100, message = "페이지 크기는 1~100 사이로 입력하세요.")
        Integer size) {

  public static final int DEFAULT_SIZE = 20;

  public PageRequest {
    if (page == null) page = 0;
    if (size == null) size = DEFAULT_SIZE;
  }

  /** LIMIT size OFFSET offset의 offset. */
  public long offset() {
    return (long) page * size;
  }
}
