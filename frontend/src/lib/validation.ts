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

export const emailRule: Rule<string> = () => null;
export const passwordRule: Rule<string> = () => null;
export const nameRule: Rule<string> = () => null;
export const phoneRule: Rule<string> = () => null;
export const agreeTermsRule: Rule<boolean> = () => null;
export const agreePrivacyRule: Rule<boolean> = () => null;
