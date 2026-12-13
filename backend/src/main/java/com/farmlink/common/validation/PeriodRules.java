package com.farmlink.common.validation;

import java.time.LocalDate;

public final class PeriodRules {

  public static final LocalDate DATE_MIN = LocalDate.of(1000, 1, 1);
  public static final LocalDate DATE_MAX = LocalDate.of(9999, 12, 31);
  public static final String DATE_RANGE_MESSAGE = "선택할 수 없는 날짜예요. 날짜를 다시 골라 주세요.";

  public static final String PERIOD_ORDER_MESSAGE = "시작일이 종료일보다 늦어요. 기간을 다시 골라 주세요.";
  public static final int PERIOD_MAX_DAYS = 366;
  public static final String PERIOD_MAX_MESSAGE = "기간은 최대 " + PERIOD_MAX_DAYS + "일까지 고를 수 있어요.";

  private PeriodRules() {}
}
