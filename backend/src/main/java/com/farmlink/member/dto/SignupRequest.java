package com.farmlink.member.dto;

import com.farmlink.member.domain.EmailNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 가입 요청(PRD 6절). email은 검증하기 전에 정규화한다. 문구는 SCREENS "입력 검증 문구"다. */
public record SignupRequest(
    @NotBlank(message = REQUIRED)
        @Email(message = EMAIL_MESSAGE)
        @Size(max = 100, message = EMAIL_MESSAGE)
        String email,
    @NotBlank(message = REQUIRED) @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MESSAGE)
        String password,
    @NotBlank(message = REQUIRED) @Size(min = 2, max = 20, message = "이름은 2~20자로 입력하세요.")
        String name,
    @NotBlank(message = REQUIRED)
        @Pattern(regexp = "010-\\d{4}-\\d{4}", message = "연락처 형식이 맞지 않습니다. 010-0000-0000처럼 입력하세요.")
        String phone,
    String regionCode) {

  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String EMAIL_MESSAGE = "이메일 형식이 맞지 않습니다. name@example.com처럼 100자 이하로 입력하세요.";

  /** 공백을 뺀 ASCII 문자(0x21~0x7E) 8~64자이고 영문과 숫자가 하나 이상이다. */
  private static final String PASSWORD_REGEX = "(?=.*[A-Za-z])(?=.*[0-9])[\\x21-\\x7E]{8,64}";

  private static final String PASSWORD_MESSAGE =
      "비밀번호는 8~64자이고 영문과 숫자를 모두 넣어야 합니다. 공백과 한글 없이 영문, 숫자, 특수문자로 입력하세요.";

  public SignupRequest {
    email = EmailNormalizer.normalize(email);
  }

  /** 비밀번호와 전화번호는 로그에 남기지 않는다. */
  @Override
  public String toString() {
    return "SignupRequest[email=%s, name=%s, regionCode=%s]".formatted(email, name, regionCode);
  }
}
