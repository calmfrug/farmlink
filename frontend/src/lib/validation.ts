import { todayKst } from './date';
import { LIMITS, fill } from './limits';
import { dailyWageOf, workMinutesOf } from './workTime';

export type Rule<V> = (value: V) => string | null;
export type FormRule<V, T> = (value: V, values: T) => string | null;
export type Rules<T> = { [K in keyof T]?: readonly FormRule<T[K], T>[] };
export type FieldErrors<T> = Partial<Record<keyof T, string>>;

export const REQUIRED_MESSAGE = '필수 항목입니다. 값을 입력하거나 고르세요.';

export const required: Rule<unknown> = (value) =>
  value === undefined ||
  value === null ||
  value === '' ||
  (Array.isArray(value) && value.length === 0)
    ? REQUIRED_MESSAGE
    : null;

export function validate<T>(values: T, rules: Rules<T>): FieldErrors<T> {
  const errors: FieldErrors<T> = {};
  for (const key in rules) {
    for (const rule of rules[key] ?? []) {
      const message = rule(values[key], values);
      if (message !== null) {
        errors[key] = message;
        break;
      }
    }
  }
  return errors;
}

const EMAIL_FORMAT = /^[\x21-\x3F\x41-\x7E]+@[\x21-\x3F\x41-\x7E]+$/;
const PASSWORD_FORMAT = /^(?=.*[A-Za-z])(?=.*[0-9])[\x21-\x7E]+$/;
const PHONE_FORMAT = /^010-\d{4}-\d{4}$/;

function outside(length: number, min: number, max: number): boolean {
  return length < min || length > max;
}

export const emailRule: Rule<string> = (value) => {
  const email = value.trim();
  return email.length > LIMITS.EMAIL_MAX || !EMAIL_FORMAT.test(email)
    ? fill('이메일 형식이 맞지 않습니다. name@example.com처럼 {EMAIL_MAX}자 이하로 입력하세요.')
    : null;
};

export const passwordRule: Rule<string> = (value) =>
  outside(value.length, LIMITS.PASSWORD_MIN, LIMITS.PASSWORD_MAX) || !PASSWORD_FORMAT.test(value)
    ? fill(
        '비밀번호는 {PASSWORD_MIN}~{PASSWORD_MAX}자이고 영문과 숫자를 모두 넣어야 합니다. 공백과 한글 없이 영문, 숫자, 특수문자로 입력하세요.',
      )
    : null;

const PASSWORD_MISMATCH_MESSAGE = '비밀번호가 일치하지 않습니다.';

function confirmRuleOf<K extends string>(key: K): FormRule<string, Record<K, string>> {
  return (value, values) => (value === values[key] ? null : PASSWORD_MISMATCH_MESSAGE);
}

export const passwordConfirmRule = confirmRuleOf('password');

export const newPasswordRule: Rule<string> = passwordRule;

export const newPasswordConfirmRule = confirmRuleOf('newPassword');

export const PASSWORD_HINT = fill(
  '{PASSWORD_MIN}~{PASSWORD_MAX}자, 영문과 숫자를 모두 넣어 주세요. 공백과 한글은 쓸 수 없어요.',
);

export const otpRule: Rule<string | undefined> = (value) =>
  value !== undefined && /^\d{6}$/.test(value) ? null : '인증번호는 숫자 6자리입니다.';

export const nameRule: Rule<string> = (value) => {
  if (value.trim() === '') {
    return REQUIRED_MESSAGE;
  }
  return outside(value.length, LIMITS.NAME_MIN, LIMITS.NAME_MAX)
    ? fill('이름은 {NAME_MIN}~{NAME_MAX}자로 입력하세요.')
    : null;
};

export const phoneRule: Rule<string> = (value) =>
  PHONE_FORMAT.test(value) ? null : '연락처 형식이 맞지 않습니다. 010-0000-0000처럼 입력하세요.';

export const agreeTermsRule: Rule<boolean> = (value) =>
  value ? null : '이용약관에 동의해야 가입할 수 있습니다.';

export const agreePrivacyRule: Rule<boolean> = (value) =>
  value ? null : '개인정보 수집·이용에 동의해야 가입할 수 있습니다.';

const NON_NEGATIVE_INT = /^\d+$/;
const INT_MAX = 2_147_483_647;

export function isNonNegativeInt(value: string): boolean {
  return NON_NEGATIVE_INT.test(value) && Number(value) <= INT_MAX;
}

export const optionalNonNegativeIntRule: Rule<string> = (value) =>
  value === '' || isNonNegativeInt(value) ? null : '0 이상의 숫자만 입력하세요.';

export function withoutSeparators(amount: string): string {
  return amount.replace(/[,\s]/g, '');
}

export const minWageRule: Rule<string> = (value) =>
  optionalNonNegativeIntRule(withoutSeparators(value));

export const maxWageRule: Rule<string> = (value) =>
  optionalNonNegativeIntRule(withoutSeparators(value)) === null
    ? null
    : '희망 급여는 0 이상으로 입력해 주세요.';

const RANGE_MESSAGE = '시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.';

export function dateRangeRule(from: string, to: string): string | null {
  return from !== '' && to !== '' && from > to ? RANGE_MESSAGE : null;
}

const MS_PER_DAY = 86_400_000;

export function periodRule(from: string, to: string): string | null {
  const range = dateRangeRule(from, to);
  if (range !== null || from === '' || to === '') {
    return range;
  }
  const days = (Date.parse(to) - Date.parse(from)) / MS_PER_DAY + 1;
  return days > LIMITS.STATS_MAX_DAYS
    ? fill('기간은 최대 {STATS_MAX_DAYS}일까지 고를 수 있습니다.')
    : null;
}

const DIGITS = /^\d+$/;

function intInRange(value: string, min: number, max: number): boolean {
  return DIGITS.test(value) && Number(value) >= min && Number(value) <= max;
}

export const titleRule: Rule<string> = (value) => {
  if (value.trim() === '') {
    return REQUIRED_MESSAGE;
  }
  return outside(value.length, LIMITS.TITLE_MIN, LIMITS.TITLE_MAX)
    ? fill('제목은 {TITLE_MIN}~{TITLE_MAX}자로 입력하세요.')
    : null;
};

export const addressRule: Rule<string> = (value) => {
  if (value.trim() === '') {
    return REQUIRED_MESSAGE;
  }
  return value.length > LIMITS.ADDRESS_MAX
    ? fill('주소는 {ADDRESS_MAX}자 이하로 입력하세요.')
    : null;
};

export const descriptionRule: Rule<string> = (value) =>
  value.length > LIMITS.DESCRIPTION_MAX
    ? fill('설명은 {DESCRIPTION_MAX}자 이하로 입력하세요.')
    : null;

export const workDetailRule: Rule<string> = (value) =>
  value.trim().length > LIMITS.WORK_DETAIL_MAX
    ? fill('세부 작업은 {WORK_DETAIL_MAX}자 이하로 입력하세요.')
    : null;

export const headcountRule: Rule<string> = (value) =>
  intInRange(value, LIMITS.HEADCOUNT_MIN, LIMITS.HEADCOUNT_MAX)
    ? null
    : fill('모집 인원은 {HEADCOUNT_MIN}~{HEADCOUNT_MAX}명으로 입력하세요.');

function isWage(value: string): boolean {
  return (
    intInRange(value, LIMITS.WAGE_MIN, LIMITS.WAGE_MAX) && Number(value) % LIMITS.WAGE_UNIT === 0
  );
}

export const dailyWageRule: Rule<string> = (value) =>
  isWage(withoutSeparators(value))
    ? null
    : fill('일당은 {WAGE_MIN}~{WAGE_MAX}원 사이에서 {WAGE_UNIT}원 단위로 입력하세요.');

type WorkTimes = { startTime: string; endTime: string; restMinutes: string };

function minutesOfWork({ startTime, endTime, restMinutes }: WorkTimes): number | null {
  return startTime === '' || endTime === ''
    ? null
    : workMinutesOf(startTime, endTime, Number(restMinutes));
}

export const endTimeRule: FormRule<string, WorkTimes> = (value, { startTime }) =>
  value === '' || startTime === '' || value > startTime
    ? null
    : '끝나는 시간은 시작 시간보다 늦게 입력하세요.';

export const restMinutesRule: FormRule<string, WorkTimes> = (_value, times) => {
  const minutes = minutesOfWork(times);
  return minutes !== null && times.endTime > times.startTime && minutes <= 0
    ? '쉬는 시간은 일하는 시간보다 짧게 입력하세요.'
    : null;
};

function isHourlyWage(wage: string): boolean {
  return (
    intInRange(wage, LIMITS.HOURLY_WAGE_MIN, LIMITS.HOURLY_WAGE_MAX) &&
    Number(wage) % LIMITS.HOURLY_WAGE_UNIT === 0
  );
}

export const hourlyWageRule: FormRule<string, WorkTimes> = (value, times) => {
  const wage = withoutSeparators(value);
  if (!isHourlyWage(wage)) {
    return fill(
      '시급은 {HOURLY_WAGE_MIN}~{HOURLY_WAGE_MAX}원 사이에서 {HOURLY_WAGE_UNIT}원 단위로 입력하세요.',
    );
  }
  const minutes = minutesOfWork(times);
  if (minutes === null || minutes <= 0) {
    return null;
  }
  const daily = dailyWageOf(Number(wage), minutes);
  return daily < LIMITS.WAGE_MIN || daily > LIMITS.WAGE_MAX
    ? fill('시급으로 계산한 하루 급여가 {WAGE_MIN}~{WAGE_MAX}원이 되게 시급이나 시간을 고치세요.')
    : null;
};

export const workDatesRule: Rule<readonly string[]> = (value) => {
  if (value.length === 0) {
    return '작업일을 1일 이상 고르세요.';
  }
  return value.length > LIMITS.WORK_DATES_MAX
    ? fill('작업일은 최대 {WORK_DATES_MAX}일까지 고르세요.')
    : null;
};

export const LOCATION_REQUIRED_MESSAGE = '주소를 검색하거나 지도를 눌러 작업 장소를 정하세요.';

export const locationRule: Rule<number | null> = (value) =>
  value === null ? LOCATION_REQUIRED_MESSAGE : null;

export const desiredWageRule: Rule<string> = (value) =>
  isWage(withoutSeparators(value))
    ? null
    : fill('희망 일당은 {WAGE_MIN}~{WAGE_MAX}원 사이에서 {WAGE_UNIT}원 단위로 입력해 주세요.');

export const desiredHourlyWageRule: Rule<string> = (value) =>
  isHourlyWage(withoutSeparators(value))
    ? null
    : fill(
        '희망 시급은 {HOURLY_WAGE_MIN}~{HOURLY_WAGE_MAX}원 사이에서 {HOURLY_WAGE_UNIT}원 단위로 입력해 주세요.',
      );

export const availableDatesRule: Rule<readonly string[]> = (value) => {
  if (value.length === 0) {
    return '일할 수 있는 날을 1일 이상 골라 주세요.';
  }
  return value.length > LIMITS.WORK_DATES_MAX
    ? fill('일할 수 있는 날은 최대 {WORK_DATES_MAX}일까지 골라 주세요.')
    : null;
};

export const introRule: Rule<string> = (value) =>
  value.length > LIMITS.INTRO_MAX ? fill('소개는 {INTRO_MAX}자 이하로 입력해 주세요.') : null;

export const offerMessageRule: Rule<string> = (value) =>
  value.length > LIMITS.OFFER_MESSAGE_MAX
    ? fill('남길 말은 {OFFER_MESSAGE_MAX}자 이하로 입력해 주세요.')
    : null;

const PHOTO_EXTENSION = /\.(jpe?g|png)$/i;
const BYTES_PER_MB = 1024 * 1024;

function photoFormatError(file: File): string | null {
  if (!PHOTO_EXTENSION.test(file.name)) {
    return 'jpg, jpeg, png 파일을 고르세요(확장자 대소문자 무관).';
  }
  if (file.size > LIMITS.FILE_MAX_MB * BYTES_PER_MB) {
    return fill('파일당 {FILE_MAX_MB}MB 이하로 올려 주세요.');
  }
  return file.name.length > LIMITS.FILE_NAME_MAX
    ? fill('파일 이름은 {FILE_NAME_MAX}자 이하로 바꿔 올려 주세요.')
    : null;
}

export function photoErrors(files: readonly File[], existingCount: number): (string | null)[] {
  let accepted = existingCount;
  return files.map((file) => {
    const error = photoFormatError(file);
    if (error !== null) {
      return error;
    }
    if (accepted >= LIMITS.FILE_MAX_COUNT) {
      return fill('사진은 공고당 {FILE_MAX_COUNT}장까지입니다.');
    }
    accepted += 1;
    return null;
  });
}

export const reasonRule: Rule<string> = (value) => {
  if (value.trim() === '') {
    return REQUIRED_MESSAGE;
  }
  return outside(value.length, LIMITS.REASON_MIN, LIMITS.REASON_MAX)
    ? fill('사유는 {REASON_MIN}~{REASON_MAX}자로 입력하세요.')
    : null;
};

export const questionRule: Rule<string> = (value) => {
  if (value.trim() === '') {
    return REQUIRED_MESSAGE;
  }
  return outside(value.length, LIMITS.QUESTION_MIN, LIMITS.QUESTION_MAX)
    ? fill('문의 내용은 {QUESTION_MIN}~{QUESTION_MAX}자로 입력하세요.')
    : null;
};

export const answerRule: Rule<string> = (value) => {
  if (value.trim() === '') {
    return REQUIRED_MESSAGE;
  }
  return outside(value.length, LIMITS.QUESTION_MIN, LIMITS.QUESTION_MAX)
    ? fill('답변은 {QUESTION_MIN}~{QUESTION_MAX}자로 입력하세요.')
    : null;
};

export const reportContentRule: Rule<string> = (value) => {
  if (value.trim() === '') {
    return REQUIRED_MESSAGE;
  }
  return outside(value.length, LIMITS.REPORT_MIN, LIMITS.REPORT_MAX)
    ? fill('신고 내용은 {REPORT_MIN}~{REPORT_MAX}자로 입력하세요.')
    : null;
};

export const optionalReasonRule: Rule<string> = (value) =>
  value === '' ? null : reasonRule(value);

export const lockedUntilRule: Rule<string> = (value) =>
  value <= todayKst() ? '만료일은 오늘 다음 날 이후로 고르세요.' : null;

export const targetDateRule: Rule<string> = (value) =>
  value >= todayKst() ? '기준일은 오늘보다 앞 날짜로 고르세요.' : null;

const CODE_FORMAT = /^[A-Z0-9_]+$/;

export const codeRule: Rule<string> = (value) => {
  if (value === '') {
    return REQUIRED_MESSAGE;
  }
  return value.length > LIMITS.CODE_MAX || !CODE_FORMAT.test(value)
    ? fill('코드는 영문 대문자, 숫자, _로 {CODE_MAX}자 이하로 입력하세요.')
    : null;
};

const CHECKIN_CODE_FORMAT = /^\d{6}$/;

export const checkinCodeRule: Rule<string> = (value) =>
  value === '' || CHECKIN_CODE_FORMAT.test(value)
    ? null
    : '현장 확인 코드는 숫자 6자리로 입력하세요.';

export const codeNameRule: Rule<string> = (value) => {
  if (value.trim() === '') {
    return REQUIRED_MESSAGE;
  }
  return outside(value.length, LIMITS.CODE_NAME_MIN, LIMITS.CODE_NAME_MAX)
    ? fill('코드 이름은 {CODE_NAME_MIN}~{CODE_NAME_MAX}자로 입력하세요.')
    : null;
};

export const sortOrderRule: Rule<string> = (value) => {
  if (value === '') {
    return REQUIRED_MESSAGE;
  }
  return isNonNegativeInt(value) ? null : '0 이상의 숫자만 입력하세요.';
};

const RATING_MIN = 1;
const RATING_MAX = 5;

export const ratingRule: Rule<number> = (value) =>
  Number.isInteger(value) && value >= RATING_MIN && value <= RATING_MAX ? null : '별점을 고르세요.';

export const reviewCommentRule: Rule<string> = (value) =>
  value.length > LIMITS.REVIEW_COMMENT_MAX
    ? fill('평가 내용은 {REVIEW_COMMENT_MAX}자 이하로 입력하세요.')
    : null;
