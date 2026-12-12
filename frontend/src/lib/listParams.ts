export type FieldRule =
  | { kind: 'oneOf'; values: readonly string[] }
  | { kind: 'date' }
  | { kind: 'nonNegativeInt' };

export type ListSchema = {
  fields: Readonly<Record<string, FieldRule>>;
  ranges?: readonly (readonly [from: string, to: string])[];
};

export type ListQuery = { page: number; values: Readonly<Record<string, string>> };

export type ApiRequest =
  | { kind: 'ready'; params: URLSearchParams }
  | { kind: 'invalidRange'; field: string; message: string };

export const RANGE_MESSAGE = '시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.';

const PAGE = /^[1-9]\d*$/;
const DATE = /^\d{4}-\d{2}-\d{2}$/;

function isDate(value: string): boolean {
  if (!DATE.test(value)) {
    return false;
  }
  const date = new Date(`${value}T00:00:00Z`);
  return !Number.isNaN(date.getTime()) && date.toISOString().startsWith(value);
}

function allows(rule: FieldRule, value: string): boolean {
  switch (rule.kind) {
    case 'oneOf':
      return rule.values.includes(value);
    case 'date':
      return isDate(value);
    case 'nonNegativeInt':
      return false;
    default: {
      const exhaustive: never = rule;
      return exhaustive;
    }
  }
}

export function parseListQuery(search: URLSearchParams, schema: ListSchema): ListQuery {
  const page = search.get('page') ?? '';
  const values: Record<string, string> = {};
  for (const [key, rule] of Object.entries(schema.fields)) {
    const value = search.get(key);
    if (value !== null && allows(rule, value)) {
      values[key] = value;
    }
  }
  return { page: PAGE.test(page) ? Number(page) : 1, values };
}

export function toApiRequest(query: ListQuery, schema: ListSchema): ApiRequest {
  for (const [from, to] of schema.ranges ?? []) {
    const start = query.values[from];
    const end = query.values[to];
    if (start !== undefined && end !== undefined && start > end) {
      return { kind: 'invalidRange', field: to, message: RANGE_MESSAGE };
    }
  }
  const params = new URLSearchParams({ page: String(query.page - 1) });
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
