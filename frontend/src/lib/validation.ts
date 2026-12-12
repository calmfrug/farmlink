import { LIMITS, fill } from './limits';

export type Rule<V> = (value: V) => string | null;
export type Rules<T> = { [K in keyof T]?: readonly Rule<T[K]>[] };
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
      const message = rule(values[key]);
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

export const newPasswordRule: Rule<string> = passwordRule;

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

export const minWageRule: Rule<string> = (value) =>
  value === '' || isNonNegativeInt(value) ? null : '0 이상의 숫자만 입력하세요.';

const RANGE_MESSAGE = '시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.';

export function dateRangeRule(from: string, to: string): string | null {
  return from !== '' && to !== '' && from > to ? RANGE_MESSAGE : null;
}
