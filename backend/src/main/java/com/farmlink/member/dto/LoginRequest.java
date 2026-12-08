package com.farmlink.member.dto;

import com.farmlink.member.domain.EmailNormalizer;
import jakarta.validation.constraints.NotEmpty;

/**
 * 로그인 요청. 값이 있는지만 검사한다(PRD 6절). 공백만 있는 password는 통과해 비밀번호 불일치로 판정한다. email은 검증하기 전에 정규화하므로 공백만 있으면
 * 빈 문자열이 되어 400이다.
 */
public record LoginRequest(
    @NotEmpty(message = REQUIRED) String email, @NotEmpty(message = REQUIRED) String password) {

  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";

  public LoginRequest {
    email = EmailNormalizer.normalize(email);
  }

  /** 비밀번호와 이메일은 로그에 남기지 않는다. */
  @Override
  public String toString() {
    return "LoginRequest[]";
  }
}
