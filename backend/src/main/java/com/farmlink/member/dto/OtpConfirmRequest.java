package com.farmlink.member.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;

public record OtpConfirmRequest(
    @NotEmpty(message = MemberInputRules.REQUIRED)
        @Pattern(regexp = "\\d{6}", message = "인증번호는 숫자 6자리입니다.")
        String code) {

  @Override
  public String toString() {
    return "OtpConfirmRequest[]";
  }
}
