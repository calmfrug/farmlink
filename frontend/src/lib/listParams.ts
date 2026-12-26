import { ApiError } from '../api/client';
import type { PathOf, QueryValues } from '../api/paths';
import { dateRangeRule, isNonNegativeInt, periodRule } from './validation';

export type FieldRule =
  | { kind: 'oneOf'; values: readonly string[] | null }
  | { kind: 'anyOf'; values: readonly string[] | null }
  | { kind: 'date' }
  | { kind: 'nonNegativeInt' }
  | { kind: 'coordinate'; min: number; max: number }
  | { kind: 'text'; max?: number };

export type UrlSchema = {
  fields: Readonly<Partial<Record<string, FieldRule>>>;
  ranges?: readonly (readonly [from: string, to: string])[];
  limitsPeriod?: boolean;
  usesCursor?: boolean;
};

export type ListSchema<P extends PathOf<'GET'>> = Omit<UrlSchema, 'fields' | 'ranges'> & {
  fields: Readonly<Partial<Record<keyof QueryValues<P>, FieldRule>>>;
  ranges?: readonly (readonly [from: keyof QueryValues<P>, to: keyof QueryValues<P>])[];
};

export type ListQuery = { page: number; values: Readonly<Record<string, string>> };

export type ApiRequest =
  | { kind: 'ready'; params: URLSearchParams }
  | { kind: 'invalidRange'; field: string; message: string };

const PAGE = /^[1-9]\d*$/;
const COORDINATE = /^-?\d+(\.\d+)?$/;
const DATE = /^\d{4}-\d{2}-\d{2}$/;

function isDate(value: string): boolean {
  if (!DATE.test(value)) {
    return false;
  }
  const date = new Date(`${value}T00:00:00Z`);
  return !Number.isNaN(date.getTime()) && date.toISOString().startsWith(value);
}

export function codesOf(value: string | undefined): string[] {
  return value === undefined ? [] : value.split(',');
}

function accepted(rule: FieldRule, value: string): string | null {
  switch (rule.kind) {
    case 'oneOf':
      return (rule.values?.includes(value) ?? value !== '') ? value : null;
    case 'anyOf': {
      const given = [...new Set(codesOf(value))].filter((code) => code !== '');
      const picked = rule.values?.filter((code) => given.includes(code)) ?? given;
      return picked.length > 0 ? picked.join(',') : null;
    }
    case 'date':
      return isDate(value) ? value : null;
    case 'nonNegativeInt':
      return isNonNegativeInt(value) ? value : null;
    case 'coordinate':
      return COORDINATE.test(value) && Number(value) >= rule.min && Number(value) <= rule.max
        ? value
        : null;
    case 'text':
      return value.trim() !== '' && value.trim().length <= (rule.max ?? Infinity)
        ? value.trim()
        : null;
    default: {
      const exhaustive: never = rule;
      return exhaustive;
    }
  }
}

export function parseListQuery(search: URLSearchParams, schema: UrlSchema): ListQuery {
  const page = search.get('page') ?? '';
  const values: Record<string, string> = {};
  for (const [key, rule] of Object.entries(schema.fields)) {
    const value = search.get(key);
    const kept = value === null || rule === undefined ? null : accepted(rule, value);
    if (kept !== null) {
      values[key] = kept;
    }
  }
  return { page: PAGE.test(page) ? Number(page) : 1, values };
}

export type DateFieldErrors = Partial<Record<'dateFrom' | 'dateTo', string>>;

export function serverDateErrors(error: unknown): DateFieldErrors {
  const found: DateFieldErrors = {};
  if (error instanceof ApiError && error.code === 'INVALID_INPUT') {
    for (const fieldError of error.fieldErrors) {
      if (fieldError.field === 'dateFrom' || fieldError.field === 'dateTo') {
        found[fieldError.field] = fieldError.message;
      }
    }
  }
  return found;
}

export function codeValuesOf(options: readonly { code: string }[] | null): string[] | null {
  return options?.map((option) => option.code) ?? null;
}

export function toApiRequest(query: ListQuery, schema: UrlSchema): ApiRequest {
  for (const [from, to] of schema.ranges ?? []) {
    const start = query.values[from];
    const end = query.values[to];
    const message = (schema.limitsPeriod ? periodRule : dateRangeRule)(start ?? '', end ?? '');
    if (message !== null) {
      return { kind: 'invalidRange', field: to, message };
    }
  }
  const params = new URLSearchParams(schema.usesCursor ? {} : { page: String(query.page - 1) });
  for (const [key, value] of Object.entries(query.values)) {
    params.set(key, value);
  }
  return { kind: 'ready', params };
}

export function changeFilters(
  search: URLSearchParams,
  changes: Readonly<Record<string, string | null>>,
): URLSearchParams {
  const next = new URLSearchParams(search);
  for (const [key, value] of Object.entries(changes)) {
    if (value === null || value === '') {
      next.delete(key);
    } else {
      next.set(key, value);
    }
  }
  next.delete('page');
  return next;
}
