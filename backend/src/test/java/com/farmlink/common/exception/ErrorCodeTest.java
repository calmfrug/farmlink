package com.farmlink.common.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ErrorCodeTest {

  private record Row(int status, String message) {}

  private static Map<String, Row> table() {
    Map<String, Row> t = new LinkedHashMap<>();
    t.put("INVALID_INPUT", new Row(400, "입력값이 올바르지 않습니다."));
    t.put("FILE_INVALID", new Row(400, "올릴 수 없는 파일입니다. 형식과 장수를 확인하세요."));
    t.put("UNAUTHORIZED", new Row(401, "로그인이 필요합니다."));
    t.put("OTP_REQUIRED", new Row(401, "인증 앱에 표시된 6자리 인증번호를 입력하세요."));
    t.put("OTP_INVALID", new Row(401, "인증번호가 올바르지 않습니다. 인증 앱의 현재 번호를 입력하세요."));
    t.put("FORBIDDEN", new Row(403, "접근 권한이 없습니다."));
    t.put("CSRF_INVALID", new Row(403, "보안 토큰이 없거나 맞지 않습니다. 토큰을 다시 받아 요청하세요."));
    t.put("ACCOUNT_SUSPENDED", new Row(403, "정지된 계정입니다. 관리자에게 문의하세요."));
    t.put("TEMPORARY_PASSWORD_EXPIRED", new Row(403, "임시 비밀번호가 만료되었습니다. 비밀번호 재설정을 다시 요청하세요."));
    t.put("PASSWORD_CHANGE_REQUIRED", new Row(403, "비밀번호를 바꾼 뒤 이용할 수 있습니다."));
    t.put("OTP_SETUP_REQUIRED", new Row(403, "인증 앱을 등록한 뒤 이용할 수 있습니다."));
    t.put("NOT_FOUND", new Row(404, "대상을 찾을 수 없습니다."));
    t.put("METHOD_NOT_ALLOWED", new Row(405, "허용하지 않는 요청 방식입니다."));
    t.put("INVALID_STATE", new Row(409, "현재 상태에서는 처리할 수 없습니다."));
    t.put("CONFLICT_RETRY", new Row(409, "잠시 후 다시 시도하세요."));
    t.put("HEADCOUNT_FULL", new Row(409, "모집 인원이 마감되었습니다."));
    t.put("SCHEDULE_CONFLICT", new Row(409, "작업자가 같은 날짜에 이미 수락된 근무가 있습니다."));
    t.put("DUPLICATE", new Row(409, "이미 처리된 요청입니다."));
    t.put("BLOCKED", new Row(409, "차단 관계인 회원의 공고에는 지원할 수 없습니다."));
    t.put("WITHDRAW_BLOCKED", new Row(409, "진행 중인 공고, 근무, 지급하지 않은 정산이 있어 탈퇴할 수 없습니다."));
    t.put("REVIEW_WINDOW_CLOSED", new Row(409, "평가 기간이 지났습니다."));
    t.put("PHOTO_QUOTA", new Row(409, "회원당 사진 용량을 넘었습니다. 모집 중인 공고의 사진을 지운 뒤 다시 올리세요."));
    t.put("TOO_MANY_ROWS", new Row(409, "엑셀 행 수 한도를 넘었습니다. 조건을 좁혀 다시 요청하세요."));
    t.put(
        "ACCEPT_CANCEL_LIMIT",
        new Row(409, "이 공고에서 최근 수락을 여러 번 취소해 더 취소할 수 없습니다. 출근하지 않은 작업자는 노쇼로 처리하세요."));
    t.put(
        "ATTENDANCE_UNCHECKED",
        new Row(
            409,
            "출근을 처리하지 않은 근무가 있어 취소할 수 없습니다. 출근으로 처리한 뒤 취소하세요. 노쇼로 처리하면" + " 이의 기한까지 취소할 수 없습니다."));
    t.put(
        "ATTENDANCE_AWAITING_POSTER",
        new Row(409, "구인자가 지난 근무의 출근을 처리하지 않아 취소할 수 없습니다. 구인자가 처리한 뒤 취소하세요."));
    t.put("PAYLOAD_TOO_LARGE", new Row(413, "요청이 너무 큽니다. 파일 크기를 줄이세요."));
    t.put("UNSUPPORTED_MEDIA_TYPE", new Row(415, "지원하지 않는 요청 형식입니다."));
    t.put("LOGIN_LOCKED", new Row(423, "로그인 실패가 많아 잠겼습니다. 잠시 후 다시 시도하세요."));
    t.put("PASSWORD_LOCKED", new Row(423, "현재 비밀번호를 여러 번 틀려 잠겼습니다. 잠시 후 다시 시도하세요."));
    t.put("DAILY_LIMIT", new Row(429, "오늘 등록할 수 있는 수를 넘었습니다. 내일 다시 등록하세요."));
    t.put("SIGNUP_LIMIT", new Row(429, "이 네트워크에서 오늘 가입할 수 있는 수를 넘었습니다. 내일 다시 가입하세요."));
    t.put("TOO_MANY_UPLOADS", new Row(429, "이미 처리 중인 사진 업로드가 있습니다. 끝난 뒤 다시 올리세요."));
    t.put("INTERNAL_ERROR", new Row(500, "일시적인 오류입니다. 잠시 후 다시 시도하세요."));
    t.put("SERVICE_UNAVAILABLE", new Row(503, "서비스를 잠시 사용할 수 없습니다. 잠시 후 다시 시도하세요."));
    return t;
  }

  @Test
  @DisplayName("ErrorCode는 API 오류 코드 표와 code 이름, HTTP 상태, 기본 message가 같다")
  void matchesApiTable() {
    Map<String, Row> actual = new LinkedHashMap<>();
    for (ErrorCode c : ErrorCode.values()) {
      actual.put(c.name(), new Row(c.status().value(), c.message()));
    }

    assertThat(actual).containsExactlyInAnyOrderEntriesOf(table());
  }
}
