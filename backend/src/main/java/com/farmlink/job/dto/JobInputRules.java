package com.farmlink.job.dto;

public final class JobInputRules {

  public static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  public static final String TITLE_MESSAGE = "제목은 5~100자로 입력하세요.";
  public static final String ADDRESS_MESSAGE = "작업 장소는 200자 이하로 입력하세요.";
  public static final String DESCRIPTION_MESSAGE = "설명은 2000자 이하로 입력하세요.";
  public static final String HEADCOUNT_MESSAGE = "모집 인원은 1~50명으로 입력하세요.";
  public static final String DAILY_WAGE_MESSAGE = "일당은 10,000원 이상 1,000,000원 이하로 입력하세요.";
  public static final String DAILY_WAGE_UNIT_MESSAGE = "일당은 1,000원 단위로 입력하세요.";
  public static final String END_TIME_MESSAGE = "끝나는 시각은 시작 시각보다 늦어야 합니다. 시간을 다시 고르세요.";
  public static final String WORK_DATES_RANGE_MESSAGE = "작업일 범위를 벗어났습니다. 등록 가능한 날짜를 다시 고르세요.";
  public static final String WORK_DATES_COUNT_MESSAGE = "작업일은 1~14개까지 고를 수 있습니다. 개수를 확인하세요.";
  public static final String WORK_DATES_DUPLICATE_MESSAGE = "같은 날짜가 두 번 들어 있습니다. 중복을 지우세요.";

  public static final int TITLE_MIN = 5;
  public static final int TITLE_MAX = 100;
  public static final int ADDRESS_MAX = 200;
  public static final int DESCRIPTION_MAX = 2000;
  public static final int HEADCOUNT_MIN = 1;
  public static final int HEADCOUNT_MAX = 50;
  public static final int DAILY_WAGE_MIN = 10_000;
  public static final int DAILY_WAGE_MAX = 1_000_000;
  public static final int DAILY_WAGE_UNIT = 1_000;
  public static final int WORK_DATES_MAX = 14;
  public static final int WORK_DATES_WINDOW_DAYS = 60;

  private JobInputRules() {}
}
