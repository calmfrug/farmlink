export const LIMITS = {
  FILE_MAX_MB: 5,
  FILE_MAX_COUNT: 5,
  FILE_NAME_MAX: 255,
  LOGIN_LOCK_MINUTES: 10,
} as const;

export function fill(template: string, values: Readonly<Record<string, number>> = LIMITS): string {
  void values;
  return template;
}
