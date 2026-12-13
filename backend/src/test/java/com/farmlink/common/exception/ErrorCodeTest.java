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
    t.put("INVALID_INPUT", new Row(400, "입력값이 올바르지 않아요."));
    t.put("FILE_INVALID", new Row(400, "올릴 수 없는 파일이에요. 형식과 장수를 확인해 주세요."));
    t.put("UNAUTHORIZED", new Row(401, "로그인이 필요해요."));
    t.put("FORBIDDEN", new Row(403, "접근 권한이 없어요."));
    t.put("CSRF_INVALID", new Row(403, "보안 토큰이 없거나 맞지 않아요. 토큰을 다시 받아 요청해 주세요."));
    t.put("ACCOUNT_SUSPENDED", new Row(403, "정지된 계정이에요. 관리자에게 문의해 주세요."));
    t.put("NOT_FOUND", new Row(404, "대상을 찾을 수 없어요."));
    t.put("METHOD_NOT_ALLOWED", new Row(405, "허용하지 않는 요청 방식이에요."));
    t.put("INVALID_STATE", new Row(409, "현재 상태에서는 처리할 수 없어요."));
    t.put("CONFLICT_RETRY", new Row(409, "잠시 후 다시 시도해 주세요."));
    t.put("HEADCOUNT_FULL", new Row(409, "모집 인원이 마감됐어요."));
    t.put("SCHEDULE_CONFLICT", new Row(409, "작업자가 같은 날짜에 이미 수락된 근무가 있어요."));
    t.put("DUPLICATE", new Row(409, "이미 처리된 요청이에요."));
    t.put("BLOCKED", new Row(409, "차단 관계인 회원의 공고에는 지원할 수 없어요."));
    t.put("WITHDRAW_BLOCKED", new Row(409, "진행 중인 공고, 근무, 미지급 정산이 있어 탈퇴할 수 없어요."));
    t.put("REVIEW_WINDOW_CLOSED", new Row(409, "평가 기간이 지났어요."));
    t.put("TOO_MANY_ROWS", new Row(409, "엑셀 행 수 한도를 넘었어요. 조건을 좁혀 다시 요청해 주세요."));
    t.put("PAYLOAD_TOO_LARGE", new Row(413, "요청이 너무 커요. 파일 크기를 줄여 주세요."));
    t.put("UNSUPPORTED_MEDIA_TYPE", new Row(415, "지원하지 않는 요청 형식이에요."));
    t.put("LOGIN_LOCKED", new Row(423, "로그인 실패가 많아 잠겼어요. 잠시 후 다시 시도해 주세요."));
    t.put("INTERNAL_ERROR", new Row(500, "잠시 문제가 생겼어요. 다시 시도해 주세요."));
    t.put("SERVICE_UNAVAILABLE", new Row(503, "서비스를 잠시 사용할 수 없어요. 잠시 후 다시 시도해 주세요."));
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
