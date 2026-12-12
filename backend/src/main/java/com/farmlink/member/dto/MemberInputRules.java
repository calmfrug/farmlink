package com.farmlink.member.dto;

public final class MemberInputRules {

  public static final String NAME_MESSAGE = "이름은 2~20자로 입력하세요.";
  public static final int NAME_MIN = 2;
  public static final int NAME_MAX = 20;

  public static final String PHONE_REGEX = "010-\\d{4}-\\d{4}";
  public static final String PHONE_MESSAGE = "연락처 형식이 맞지 않습니다. 010-0000-0000처럼 입력하세요.";

  public static final String PASSWORD_REGEX = "(?=.*[A-Za-z])(?=.*[0-9])[\\x21-\\x7E]{8,64}";
  public static final String PASSWORD_MESSAGE =
      "비밀번호는 8~64자이고 영문과 숫자를 모두 넣어야 합니다. 공백과 한글 없이 영문, 숫자, 특수문자로 입력하세요.";

  public static final String PASSWORD_MISMATCH_MESSAGE = "비밀번호가 맞지 않습니다.";

  public static final int REASON_MIN = 2;
  public static final int REASON_MAX = 500;
  public static final String REASON_MESSAGE = "사유는 2~500자로 입력하세요.";

  public static final String EMAIL_PRINTABLE_ASCII_NOT_WITHDRAWN_DOMAIN_REGEX =
      "(?!.*@deleted\\.local$)[\\x21-\\x7E]*";
  public static final String EMAIL_MESSAGE = "이메일 형식이 맞지 않습니다. name@example.com처럼 100자 이하로 입력하세요.";

  public static final String TERMS_MESSAGE = "이용약관에 동의해야 가입할 수 있습니다.";
  public static final String PRIVACY_MESSAGE = "개인정보 수집·이용에 동의해야 가입할 수 있습니다.";

  public static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";

  private MemberInputRules() {}
}
