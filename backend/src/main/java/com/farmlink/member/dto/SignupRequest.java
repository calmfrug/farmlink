package com.farmlink.member.dto;

import com.farmlink.member.domain.EmailNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SignupRequest(
    @NotBlank(message = REQUIRED)
        @Email(message = EMAIL_MESSAGE)
        @Size(max = 100, message = EMAIL_MESSAGE)
        String email,
    @NotBlank(message = REQUIRED)
        @Pattern(
            regexp = MemberInputRules.PASSWORD_REGEX,
            message = MemberInputRules.PASSWORD_MESSAGE)
        String password,
    @NotBlank(message = REQUIRED) @Size(min = 2, max = 20, message = MemberInputRules.NAME_MESSAGE)
        String name,
    @NotBlank(message = REQUIRED)
        @Pattern(regexp = MemberInputRules.PHONE_REGEX, message = MemberInputRules.PHONE_MESSAGE)
        String phone,
    String regionCode) {

  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String EMAIL_MESSAGE = "이메일 형식이 맞지 않습니다. name@example.com처럼 100자 이하로 입력하세요.";

  public SignupRequest {
    email = EmailNormalizer.normalize(email);
  }

  @Override
  public String toString() {
    return "SignupRequest[email=%s, name=%s, regionCode=%s]".formatted(email, name, regionCode);
  }
}
