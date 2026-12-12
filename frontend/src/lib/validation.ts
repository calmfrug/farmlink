export type Rule<V> = (value: V) => string | null;
export type Rules<T> = { [K in keyof T]?: readonly Rule<T[K]>[] };
export type FieldErrors<T> = Partial<Record<keyof T, string>>;

export const required: Rule<unknown> = () => null;

export function validate<T>(values: T, rules: Rules<T>): FieldErrors<T> {
  void values;
  void rules;
  return {};
}
