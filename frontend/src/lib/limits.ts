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
} as const;

const PLACEHOLDER = /\{([A-Z_]+)\}/g;
const numberFormat = new Intl.NumberFormat('ko-KR');

export function fill(template: string, values: Readonly<Record<string, number>> = LIMITS): string {
  return template.replace(PLACEHOLDER, (placeholder, name: string) =>
    name in values ? numberFormat.format(values[name] ?? 0) : placeholder,
  );
}
