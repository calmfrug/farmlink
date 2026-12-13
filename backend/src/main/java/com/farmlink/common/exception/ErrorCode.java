package com.farmlink.common.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
  INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않아요."),
  FILE_INVALID(HttpStatus.BAD_REQUEST, "올릴 수 없는 파일이에요. 형식과 장수를 확인해 주세요."),
  UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요해요."),
  FORBIDDEN(HttpStatus.FORBIDDEN, "접근 권한이 없어요."),
  CSRF_INVALID(HttpStatus.FORBIDDEN, "보안 토큰이 없거나 맞지 않아요. 토큰을 다시 받아 요청해 주세요."),
  ACCOUNT_SUSPENDED(HttpStatus.FORBIDDEN, "정지된 계정이에요. 관리자에게 문의해 주세요."),
  NOT_FOUND(HttpStatus.NOT_FOUND, "대상을 찾을 수 없어요."),
  METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "허용하지 않는 요청 방식이에요."),
  INVALID_STATE(HttpStatus.CONFLICT, "현재 상태에서는 처리할 수 없어요."),
  CONFLICT_RETRY(HttpStatus.CONFLICT, "잠시 후 다시 시도해 주세요."),
  HEADCOUNT_FULL(HttpStatus.CONFLICT, "모집 인원이 마감됐어요."),
  SCHEDULE_CONFLICT(HttpStatus.CONFLICT, "작업자가 같은 날짜에 이미 수락된 근무가 있어요."),
  DUPLICATE(HttpStatus.CONFLICT, "이미 처리된 요청이에요."),
  BLOCKED(HttpStatus.CONFLICT, "차단 관계인 회원의 공고에는 지원할 수 없어요."),
  WITHDRAW_BLOCKED(HttpStatus.CONFLICT, "진행 중인 공고, 근무, 미지급 정산이 있어 탈퇴할 수 없어요."),
  REVIEW_WINDOW_CLOSED(HttpStatus.CONFLICT, "평가 기간이 지났어요."),
  TOO_MANY_ROWS(HttpStatus.CONFLICT, "엑셀 행 수 한도를 넘었어요. 조건을 좁혀 다시 요청해 주세요."),
  PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "요청이 너무 커요. 파일 크기를 줄여 주세요."),
  UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 요청 형식이에요."),
  LOGIN_LOCKED(HttpStatus.LOCKED, "로그인 실패가 많아 잠겼어요. 잠시 후 다시 시도해 주세요."),
  INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "잠시 문제가 생겼어요. 다시 시도해 주세요."),
  SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "서비스를 잠시 사용할 수 없어요. 잠시 후 다시 시도해 주세요.");

  private final HttpStatus status;
  private final String message;

  ErrorCode(HttpStatus status, String message) {
    this.status = status;
    this.message = message;
  }

  public HttpStatus status() {
    return status;
  }

  public String message() {
    return message;
  }
}
