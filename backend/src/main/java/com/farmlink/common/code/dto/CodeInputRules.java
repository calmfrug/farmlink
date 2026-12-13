package com.farmlink.common.code.dto;

public final class CodeInputRules {

  public static final int CODE_MAX = 20;
  public static final String CODE_REGEX = "[A-Z0-9_]{1," + CODE_MAX + "}";
  public static final String CODE_MESSAGE = "코드는 영문 대문자, 숫자, _로 " + CODE_MAX + "자 이하로 입력해 주세요.";

  public static final int CODE_NAME_MIN = 1;
  public static final int CODE_NAME_MAX = 50;
  public static final String CODE_NAME_MESSAGE = "코드 이름은 1~50자로 입력해 주세요.";

  public static final String SORT_ORDER_MESSAGE = "0 이상의 숫자만 입력해 주세요.";
  public static final String USE_YN_MESSAGE = "사용 여부는 Y 또는 N으로 보내 주세요.";
  public static final String REQUIRED = "필수 항목이에요. 값을 입력하거나 골라 주세요.";

  private CodeInputRules() {}
}
