package com.farmlink.common.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class BusinessExceptionTest {

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "  "})
  @DisplayName("message가 null이거나 비어 있으면 ErrorCode의 기본 message를 쓴다")
  void blankMessageFallsBackToDefault(String message) {
    BusinessException e = new BusinessException(ErrorCode.NOT_FOUND, message);

    assertThat(e.getMessage()).isEqualTo(ErrorCode.NOT_FOUND.message());
  }

  @Test
  @DisplayName("message가 있으면 그 값을 쓴다")
  void givenMessageIsKept() {
    String message = "이미 가입된 이메일입니다.";
    BusinessException e = new BusinessException(ErrorCode.DUPLICATE, message);

    assertThat(e.getMessage()).isEqualTo(message);
  }
}
