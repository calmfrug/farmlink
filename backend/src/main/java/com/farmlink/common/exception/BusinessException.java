package com.farmlink.common.exception;

import java.util.List;

public class BusinessException extends RuntimeException {

  private final ErrorCode errorCode;
  private final List<FieldError> fieldErrors;

  public BusinessException(ErrorCode errorCode) {
    this(errorCode, errorCode.message(), List.of());
  }

  public BusinessException(ErrorCode errorCode, String message) {
    this(errorCode, message, List.of());
  }

  public BusinessException(ErrorCode errorCode, String message, List<FieldError> fieldErrors) {
    super(message == null || message.isBlank() ? errorCode.message() : message);
    this.errorCode = errorCode;
    this.fieldErrors = fieldErrors == null ? List.of() : List.copyOf(fieldErrors);
  }

  public ErrorCode errorCode() {
    return errorCode;
  }

  public List<FieldError> fieldErrors() {
    return fieldErrors;
  }
}
