package com.farmlink.report.dto;

public final class ReportInputRules {

  public static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";

  public static final int CONTENT_MIN = 10;
  public static final int CONTENT_MAX = 1000;
  public static final String CONTENT_MESSAGE = "신고 내용은 10~1,000자로 입력하세요.";

  public static final int COMMENT_MIN = 2;
  public static final int COMMENT_MAX = 500;
  public static final String COMMENT_MESSAGE = "사유는 2~500자로 입력하세요.";

  public static final String UNSELECTABLE_MESSAGE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";

  private ReportInputRules() {}
}
