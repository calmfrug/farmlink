export type FieldRule = { kind: 'oneOf'; values: readonly string[] } | { kind: 'date' };

export type ListSchema = {
  fields: Readonly<Record<string, FieldRule>>;
  ranges?: readonly (readonly [from: string, to: string])[];
};

export type ListQuery = { page: number; values: Readonly<Record<string, string>> };

export type ApiRequest =
  | { kind: 'ready'; params: URLSearchParams }
  | { kind: 'invalidRange'; field: string; message: string };

export function parseListQuery(search: URLSearchParams, schema: ListSchema): ListQuery {
  void search;
  void schema;
  return { page: 0, values: {} };
}

export function toApiRequest(query: ListQuery, schema: ListSchema): ApiRequest {
  void query;
  void schema;
  return { kind: 'ready', params: new URLSearchParams() };
}

export function changeFilters(
  search: URLSearchParams,
  changes: Readonly<Record<string, string | null>>,
): URLSearchParams {
  void changes;
  return search;
}
