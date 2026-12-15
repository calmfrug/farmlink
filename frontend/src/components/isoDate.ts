import type { DateInput } from '@astryxdesign/core/DateInput';

export type ISODateString = NonNullable<Parameters<typeof DateInput>[0]['value']>;

export function isISODate(value: string | null | undefined): value is ISODateString {
  return value !== undefined && value !== null && /^\d{4}-\d{2}-\d{2}$/.test(value);
}
