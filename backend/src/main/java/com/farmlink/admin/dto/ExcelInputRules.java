package com.farmlink.admin.dto;

import java.time.LocalDate;

public final class ExcelInputRules {

  public static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";

  public static final String PERIOD_ORDER_MESSAGE = "시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.";

  public static final LocalDate DATE_MIN = LocalDate.of(1000, 1, 1);
  public static final LocalDate DATE_MAX = LocalDate.of(9999, 12, 31);
  public static final String DATE_RANGE_MESSAGE = "선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.";

  private ExcelInputRules() {}
}
