package com.farmlink.common.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
  INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다."),
  FILE_INVALID(HttpStatus.BAD_REQUEST, "올릴 수 없는 파일입니다. 형식과 장수를 확인하세요."),
  UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
  OTP_REQUIRED(HttpStatus.UNAUTHORIZED, "인증 앱에 표시된 6자리 인증번호를 입력하세요."),
  OTP_INVALID(HttpStatus.UNAUTHORIZED, "인증번호가 올바르지 않습니다. 인증 앱의 현재 번호를 입력하세요."),
  FORBIDDEN(HttpStatus.FORBIDDEN, "접근 권한이 없습니다."),
  CSRF_INVALID(HttpStatus.FORBIDDEN, "보안 토큰이 없거나 맞지 않습니다. 토큰을 다시 받아 요청하세요."),
  ACCOUNT_SUSPENDED(HttpStatus.FORBIDDEN, "정지된 계정입니다. 관리자에게 문의하세요."),
  TEMPORARY_PASSWORD_EXPIRED(HttpStatus.FORBIDDEN, "임시 비밀번호가 만료되었습니다. 비밀번호 재설정을 다시 요청하세요."),
  PASSWORD_CHANGE_REQUIRED(HttpStatus.FORBIDDEN, "비밀번호를 바꾼 뒤 이용할 수 있습니다."),
  OTP_SETUP_REQUIRED(HttpStatus.FORBIDDEN, "인증 앱을 등록한 뒤 이용할 수 있습니다."),
  NOT_FOUND(HttpStatus.NOT_FOUND, "대상을 찾을 수 없습니다."),
  METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "허용하지 않는 요청 방식입니다."),
  INVALID_STATE(HttpStatus.CONFLICT, "현재 상태에서는 처리할 수 없습니다."),
  CONFLICT_RETRY(HttpStatus.CONFLICT, "잠시 후 다시 시도하세요."),
  HEADCOUNT_FULL(HttpStatus.CONFLICT, "모집 인원이 마감되었습니다."),
  SCHEDULE_CONFLICT(HttpStatus.CONFLICT, "작업자가 같은 날짜에 이미 수락된 근무가 있습니다."),
  DUPLICATE(HttpStatus.CONFLICT, "이미 처리된 요청입니다."),
  BLOCKED(HttpStatus.CONFLICT, "차단 관계인 회원의 공고에는 지원할 수 없습니다."),
  WITHDRAW_BLOCKED(HttpStatus.CONFLICT, "진행 중인 공고, 근무, 지급하지 않은 정산이 있어 탈퇴할 수 없습니다."),
  REVIEW_WINDOW_CLOSED(HttpStatus.CONFLICT, "평가 기간이 지났습니다."),
  PHOTO_QUOTA(HttpStatus.CONFLICT, "회원당 사진 용량을 넘었습니다. 모집 중인 공고의 사진을 지운 뒤 다시 올리세요."),
  TOO_MANY_ROWS(HttpStatus.CONFLICT, "엑셀 행 수 한도를 넘었습니다. 조건을 좁혀 다시 요청하세요."),
  ACCEPT_CANCEL_LIMIT(
      HttpStatus.CONFLICT, "이 공고에서 최근 수락을 여러 번 취소해 더 취소할 수 없습니다. 출근하지 않은 작업자는 노쇼로 처리하세요."),
  ATTENDANCE_UNCHECKED(
      HttpStatus.CONFLICT,
      "출근을 처리하지 않은 근무가 있어 취소할 수 없습니다. 출근으로 처리한 뒤 취소하세요. 노쇼로 처리하면" + " 이의 기한까지 취소할 수 없습니다."),
  ATTENDANCE_AWAITING_POSTER(
      HttpStatus.CONFLICT, "구인자가 지난 근무의 출근을 처리하지 않아 취소할 수 없습니다. 구인자가 처리한 뒤 취소하세요."),
  PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "요청이 너무 큽니다. 파일 크기를 줄이세요."),
  UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 요청 형식입니다."),
  LOGIN_LOCKED(HttpStatus.LOCKED, "로그인 실패가 많아 잠겼습니다. 잠시 후 다시 시도하세요."),
  PASSWORD_LOCKED(HttpStatus.LOCKED, "현재 비밀번호를 여러 번 틀려 잠겼습니다. 잠시 후 다시 시도하세요."),
  DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "오늘 등록할 수 있는 수를 넘었습니다. 내일 다시 등록하세요."),
  SIGNUP_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "이 네트워크에서 오늘 가입할 수 있는 수를 넘었습니다. 내일 다시 가입하세요."),
  TOO_MANY_UPLOADS(HttpStatus.TOO_MANY_REQUESTS, "이미 처리 중인 사진 업로드가 있습니다. 끝난 뒤 다시 올리세요."),
  INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류입니다. 잠시 후 다시 시도하세요."),
  SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "서비스를 잠시 사용할 수 없습니다. 잠시 후 다시 시도하세요.");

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
