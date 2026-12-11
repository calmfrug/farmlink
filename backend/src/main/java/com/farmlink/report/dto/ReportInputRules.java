package com.farmlink.report.dto;

import java.time.LocalDate;

public final class ReportInputRules {

  public static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";

  public static final int CONTENT_MIN = 10;
  public static final int CONTENT_MAX = 1000;
  public static final String CONTENT_MESSAGE = "신고 내용은 10~1,000자로 입력하세요.";

  public static final int COMMENT_MIN = 2;
  public static final int COMMENT_MAX = 500;
  public static final String COMMENT_MESSAGE = "사유는 2~500자로 입력하세요.";

  public static final int PERIOD_MAX_DAYS = 366;
  public static final String PERIOD_ORDER_MESSAGE = "시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.";
  public static final String PERIOD_MAX_MESSAGE = "기간은 최대 " + PERIOD_MAX_DAYS + "일까지 고를 수 있습니다.";

  public static final LocalDate DATE_MIN = LocalDate.of(1000, 1, 1);
  public static final LocalDate DATE_MAX = LocalDate.of(9999, 12, 31);
  public static final String DATE_RANGE_MESSAGE = "선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.";

  public static final String UNSELECTABLE_MESSAGE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";

  private ReportInputRules() {}
}
