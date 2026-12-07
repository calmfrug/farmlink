package com.farmlink.common.exception;

import java.util.List;

/** 서비스가 던지는 업무 예외. message를 주지 않으면 ErrorCode의 기본 message를 쓴다. */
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
    super(message);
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
