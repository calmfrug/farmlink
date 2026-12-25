package com.farmlink.member.dto;

import com.farmlink.member.domain.EmailNormalizer;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record LoginRequest(
    @NotEmpty(message = REQUIRED)
        @Size(max = MemberInputRules.EMAIL_MAX, message = MemberInputRules.EMAIL_MESSAGE)
        String email,
    @NotEmpty(message = REQUIRED)
        @Size(
            max = MemberInputRules.PASSWORD_MAX,
            message = MemberInputRules.LOGIN_PASSWORD_MESSAGE)
        String password,
    @Pattern(regexp = "\\d{6}", message = OTP_FORMAT) String otp) {

  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String OTP_FORMAT = "인증번호는 숫자 6자리입니다.";

  public LoginRequest {
    email = EmailNormalizer.normalize(email);
  }

  @Override
  public String toString() {
    return "LoginRequest[]";
  }
}
