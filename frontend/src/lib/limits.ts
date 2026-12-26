export const LIMITS = {
  FILE_MAX_MB: 5,
  FILE_MAX_COUNT: 5,
  FILE_NAME_MAX: 255,
  LOGIN_LOCK_MINUTES: 10,
  EMAIL_MAX: 100,
  PASSWORD_MIN: 8,
  PASSWORD_MAX: 64,
  NAME_MIN: 2,
  NAME_MAX: 20,
  TITLE_MIN: 5,
  TITLE_MAX: 100,
  ADDRESS_MAX: 200,
  DESCRIPTION_MAX: 2000,
  WORK_DETAIL_MAX: 30,
  HEADCOUNT_MIN: 1,
  HEADCOUNT_MAX: 50,
  WAGE_MIN: 10000,
  WAGE_MAX: 1000000,
  WAGE_UNIT: 1000,
  HOURLY_WAGE_MIN: 5000,
  HOURLY_WAGE_MAX: 100000,
  HOURLY_WAGE_UNIT: 10,
  WORK_DATES_MAX: 14,
  WORK_DATE_RANGE_DAYS: 60,
  REASON_MIN: 2,
  REASON_MAX: 500,
  QUESTION_MIN: 2,
  QUESTION_MAX: 500,
  INTRO_MAX: 1000,
  OFFER_MESSAGE_MAX: 200,
  REVIEW_COMMENT_MAX: 500,
  REPORT_MIN: 10,
  REPORT_MAX: 1000,
  KEYWORD_MAX: 50,
  CODE_MAX: 20,
  CODE_NAME_MIN: 1,
  CODE_NAME_MAX: 50,
  STATS_MAX_DAYS: 366,
} as const;

const PLACEHOLDER = /\{([A-Z_]+)\}/g;
const numberFormat = new Intl.NumberFormat('ko-KR');

export function fill(template: string, values: Readonly<Record<string, number>> = LIMITS): string {
  return template.replace(PLACEHOLDER, (placeholder, name: string) =>
    name in values ? numberFormat.format(values[name] ?? 0) : placeholder,
  );
}
