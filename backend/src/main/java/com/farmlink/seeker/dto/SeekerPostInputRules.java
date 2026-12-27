package com.farmlink.seeker.dto;

import com.farmlink.job.domain.WageType;
import com.farmlink.job.dto.DailyWage;
import com.farmlink.job.dto.JobInputRules;

public final class SeekerPostInputRules {

  public static final String DESIRED_WAGE_MESSAGE =
      "희망 일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력해 주세요.";
  public static final String DESIRED_HOURLY_WAGE_MESSAGE =
      "희망 시급은 5,000~100,000원 사이에서 10원 단위로 입력해 주세요.";
  public static final String MAX_WAGE_MESSAGE = "희망 급여는 0 이상으로 입력해 주세요.";
  public static final int AVAILABLE_ON_MAX = 31;
  public static final String AVAILABLE_ON_MESSAGE = "날짜는 최대 " + AVAILABLE_ON_MAX + "일까지 고를 수 있습니다.";
  public static final String INTRO_MESSAGE = "소개는 1,000자 이하로 입력해 주세요.";
  public static final String AVAILABLE_DATES_EMPTY_MESSAGE = "일할 수 있는 날을 1일 이상 골라 주세요.";
  public static final String AVAILABLE_DATES_TOO_MANY_MESSAGE = "일할 수 있는 날은 최대 14일까지 골라 주세요.";
  public static final String AVAILABLE_DATES_RANGE_MESSAGE = "고를 수 있는 날짜 범위를 벗어났어요. 날짜를 다시 골라 주세요.";
  public static final String AVAILABLE_DATES_DUPLICATE_MESSAGE = "같은 날짜가 두 번 들어 있어요. 중복을 지워 주세요.";

  public static final String OFFER_MESSAGE_MESSAGE = "남길 말은 200자 이하로 입력해 주세요.";

  public static final int INTRO_MAX = 1000;
  public static final int OFFER_MESSAGE_MAX = 200;
  public static final int OFFERS_PER_JOB_MAX = 20;
  public static final int OFFERS_PER_WORKER_DAY_MAX = 3;
  public static final int POSTS_PER_DAY_MAX = 3;

  private static final DailyWage.Validator DAILY_WAGE = new DailyWage.Validator();

  private SeekerPostInputRules() {}

  public static boolean desiredWageAllowed(WageType type, int value) {
    return type == WageType.HOURLY
        ? JobInputRules.hourlyWageAllowed(value)
        : DAILY_WAGE.isValid(value, null);
  }

  public static String desiredWageMessage(WageType type) {
    return type == WageType.HOURLY ? DESIRED_HOURLY_WAGE_MESSAGE : DESIRED_WAGE_MESSAGE;
  }
}
