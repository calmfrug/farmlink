package com.farmlink.common.exception;

import java.util.List;

public record ErrorResponse(String code, String message, List<FieldError> fieldErrors) {

  public ErrorResponse {
    fieldErrors = fieldErrors == null ? List.of() : List.copyOf(fieldErrors);
  }

  public static ErrorResponse of(ErrorCode code) {
    return new ErrorResponse(code.name(), code.message(), List.of());
  }

  public static ErrorResponse of(ErrorCode code, List<FieldError> fieldErrors) {
    return new ErrorResponse(code.name(), code.message(), fieldErrors);
  }
}
