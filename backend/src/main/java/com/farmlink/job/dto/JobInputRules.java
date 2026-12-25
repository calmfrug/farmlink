package com.farmlink.job.dto;

import com.farmlink.common.validation.PeriodRules;

public final class JobInputRules {

  public static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  public static final String REQUEST_KEY_HEADER = "Idempotency-Key";
  public static final String REQUEST_KEY_PATTERN = "[A-Za-z0-9-]{1,64}";
  public static final String REQUEST_KEY_MESSAGE = "요청 키 형식이 올바르지 않습니다. 화면을 새로 고친 뒤 다시 등록하세요.";
  public static final String TITLE_MESSAGE = "제목은 5~100자로 입력하세요.";
  public static final String ADDRESS_MESSAGE = "주소는 200자 이하로 입력하세요.";
  public static final String DESCRIPTION_MESSAGE = "설명은 2,000자 이하로 입력하세요.";
  public static final String HEADCOUNT_MESSAGE = "모집 인원은 1~50명으로 입력하세요.";
  public static final String DAILY_WAGE_MESSAGE = "일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력하세요.";
  public static final String WORK_DATES_EMPTY_MESSAGE = "작업일을 1일 이상 고르세요.";
  public static final String WORK_DATES_TOO_MANY_MESSAGE = "작업일은 최대 14일까지 고르세요.";
  public static final String WORK_DATES_RANGE_MESSAGE = "작업일 범위를 벗어났습니다. 등록 가능한 날짜를 다시 고르세요.";
  public static final String WORK_DATES_NOT_OF_JOB_MESSAGE = "공고의 작업일이 아닌 날짜가 있습니다. 날짜를 다시 고르세요.";
  public static final String WORK_DATES_DUPLICATE_MESSAGE = "같은 날짜가 두 번 들어 있습니다. 중복을 지우세요.";

  public static final String SEARCH_DATE_RANGE_MESSAGE = PeriodRules.PERIOD_ORDER_MESSAGE;
  public static final String SEARCH_DATE_OUT_OF_RANGE_MESSAGE = PeriodRules.DATE_RANGE_MESSAGE;
  public static final String MIN_WAGE_MESSAGE = "0 이상의 숫자만 입력하세요.";
  public static final String SEARCH_RADIUS_MESSAGE = "반경은 1, 3, 5, 10, 20, 50km 중에서 고르세요.";
  public static final String SEARCH_SORT_DISTANCE_MESSAGE = "가까운순은 기준 위치가 있을 때만 쓸 수 있습니다.";
  public static final String KEYWORD_MESSAGE = "검색어는 50자 이하로 입력하세요.";
  public static final String QUESTION_MESSAGE = "문의 내용은 2~500자로 입력하세요.";
  public static final String ANSWER_MESSAGE = "답변은 2~500자로 입력하세요.";

  public static final int TITLE_MIN = 5;
  public static final int TITLE_MAX = 100;
  public static final int ADDRESS_MAX = 200;
  public static final int DESCRIPTION_MAX = 2000;
  public static final int HEADCOUNT_MIN = 1;
  public static final int HEADCOUNT_MAX = 50;
  public static final int DAILY_WAGE_MIN = 10_000;
  public static final int DAILY_WAGE_MAX = 1_000_000;
  public static final int DAILY_WAGE_UNIT = 1_000;
  public static final int PHOTOS_MAX = 5;
  public static final long PHOTO_BYTES_PER_MEMBER_MAX = 500L * 1024 * 1024;
  public static final int WORK_DATES_MAX = 14;
  public static final int WORK_DATES_WINDOW_DAYS = 60;
  public static final int KEYWORD_MAX = 50;
  public static final int QUESTION_MIN = 2;
  public static final int QUESTION_MAX = 500;
  public static final int QUESTIONS_PER_ASKER_MAX = 5;
  public static final int JOBS_PER_DAY_MAX = 10;
  public static final int QUESTIONS_PER_DAY_MAX = 30;

  private JobInputRules() {}
}
