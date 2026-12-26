import type { QueryClient } from '@tanstack/react-query';
import { ApiError, isErrorCode, type FieldError } from './apiError';
import { todayKst } from '../lib/date';
import { removeDrafts, saveOpenForms } from '../lib/draft';
import { clearSession } from './queryClient';
import type { Method, OptionsArgument, PathOf, QueryValues, ResultOf } from './paths';
import type { components } from './schema';

export { ApiError, type ErrorCode, type FieldError } from './apiError';

export type CsrfTokenInfo = components['schemas']['CsrfTokenInfo'];

type Navigate = (to: string) => void;

export const REQUEST_TIMEOUT_MS = 15000;
export const FILE_TIMEOUT_MS = 60000;

const MUTATING_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);
const LOGGED_STATUSES = new Set([405, 415]);
const NO_LOGIN_REDIRECT = new Set(['POST /api/auth/login', 'GET /api/members/me']);

let sessionGeneration = 0;
let sessionEnding = false;

let navigate: Navigate = (to) => {
  window.location.assign(to);
};

export function setNavigator(next: Navigate): void {
  navigate = next;
}

export function beginSessionEnd(): void {
  sessionGeneration += 1;
  sessionEnding = true;
}

export function finishSessionEnd(): void {
  sessionGeneration += 1;
  sessionEnding = false;
}

export function isSessionEnding(): boolean {
  return sessionEnding;
}

export function currentSessionGeneration(): number {
  return sessionGeneration;
}

export function isSessionCurrent(startedIn: number): boolean {
  return !sessionEnding && startedIn === sessionGeneration;
}

export function redirectToLogin(client?: QueryClient): void {
  if (sessionEnding) {
    removeDrafts();
  } else {
    saveOpenForms();
  }
  clearSession(client);
  navigate(`/login?next=${encodeURIComponent(currentPath())}&expired=1`);
}

export function redirectIfUnauthorized(error: unknown): void {
  if (error instanceof ApiError && error.status === 401) {
    redirectToLogin();
  }
}

export function refreshCsrf(): Promise<CsrfTokenInfo> {
  return api('GET', '/api/auth/csrf');
}

type LooseQuery = Readonly<Record<string, string | undefined>>;

type LooseOptions = {
  path?: Readonly<Record<string, string | number>>;
  query?: LooseQuery;
  body?: object;
  headers?: Readonly<Record<string, string>>;
  signal?: AbortSignal;
  cache?: RequestCache;
};

function queryString(query: LooseQuery): string {
  const params = new URLSearchParams();
  for (const [name, value] of Object.entries(query)) {
    if (value !== undefined) {
      params.set(name, value);
    }
  }
  return params.toString();
}

function urlOf(path: string, { path: values = {}, query }: LooseOptions): string {
  const url = path.replace(/\{(\w+)\}/g, (_, name: string) =>
    encodeURIComponent(String(values[name])),
  );
  return query === undefined ? url : `${url}?${queryString(query)}`;
}

function initOf(method: Method, { body, headers, signal, cache }: LooseOptions): RequestInit {
  const common = { method, signal, cache };
  if (body === undefined || body instanceof FormData) {
    return { ...common, headers: { ...headers }, ...(body === undefined ? {} : { body }) };
  }
  return {
    ...common,
    headers: { 'Content-Type': 'application/json', ...headers },
    body: JSON.stringify(body),
  };
}

export function api<M extends Method, P extends PathOf<M>>(
  method: M,
  path: P,
  ...options: OptionsArgument<M, P>
): Promise<ResultOf<M, P>>;
export function api(method: Method, path: string, options: LooseOptions = {}): Promise<unknown> {
  return requestJson(urlOf(path, options), initOf(method, options));
}

export async function requestJson<T>(path: string, init: RequestInit = {}): Promise<T> {
  const exchange = await request(path, init);
  if (exchange.response.status === 204) {
    return exchange.read(() => readJson<T>(new Response('null')));
  }
  return exchange.read(readJson<T>);
}

const EXCEL_KIND = {
  '/api/admin/members/excel': 'members',
  '/api/admin/stats/excel': 'stats',
  '/api/admin/settlements/excel': 'settlements',
} as const;

export type ExcelPath = keyof typeof EXCEL_KIND;

export type Download = { blob: Blob; filename: string };

const FILENAME_STAR = /filename\*\s*=\s*UTF-8'[^']*'([^;\s]+)/i;
const FILENAME_PLAIN = /filename\s*=\s*(?:"([^"]*)"|([^;\s]*))/i;

function decodedStar(disposition: string): string | null {
  const encoded = FILENAME_STAR.exec(disposition)?.[1];
  if (encoded === undefined) {
    return null;
  }
  try {
    return decodeURIComponent(encoded);
  } catch {
    return null;
  }
}

function plainName(disposition: string): string | null {
  const match = FILENAME_PLAIN.exec(disposition);
  return (match?.[1] ?? match?.[2])?.trim() || null;
}

function filenameOf(disposition: string | null): string | null {
  if (disposition === null) {
    return null;
  }
  return decodedStar(disposition) ?? plainName(disposition);
}

export function download<P extends ExcelPath>(path: P, params?: QueryValues<P>): Promise<Download>;
export async function download(path: ExcelPath, params: LooseQuery = {}): Promise<Download> {
  const query = queryString(params);
  const exchange = await request(query === '' ? path : `${path}?${query}`, {}, true);
  const filename =
    filenameOf(exchange.response.headers.get('Content-Disposition')) ??
    `farmlink-${EXCEL_KIND[path]}-${todayKst().replaceAll('-', '')}.xlsx`;
  return { blob: await exchange.read((response) => response.blob()), filename };
}

async function request(path: string, init: RequestInit, fileDownload = false): Promise<Exchange> {
  const method = (init.method ?? 'GET').toUpperCase();
  const generation = sessionGeneration;
  let result = await send(path, init, method, fileDownload);
  if (
    result instanceof ApiError &&
    result.code === 'CSRF_INVALID' &&
    MUTATING_METHODS.has(method)
  ) {
    await refreshCsrf();
    result = await send(path, init, method, fileDownload);
  }
  if (result instanceof ApiError) {
    if (
      result.status === 401 &&
      !NO_LOGIN_REDIRECT.has(`${method} ${path}`) &&
      isSessionCurrent(generation)
    ) {
      redirectToLogin();
    }
    throw result;
  }
  return result;
}

type Exchange = {
  response: Response;
  read: <T>(reader: (response: Response) => Promise<T>) => Promise<T>;
};

async function send(
  path: string,
  init: RequestInit,
  method: string,
  fileDownload: boolean,
): Promise<Exchange | ApiError> {
  const headers = new Headers(init.headers);
  const token = readCookie('XSRF-TOKEN');
  if (MUTATING_METHODS.has(method) && token !== null) {
    headers.set('X-XSRF-TOKEN', token);
  }
  const controller = new AbortController();
  const timer = setTimeout(
    () => controller.abort(),
    init.body instanceof FormData || fileDownload ? FILE_TIMEOUT_MS : REQUEST_TIMEOUT_MS,
  );
  const cancel = () => controller.abort();
  init.signal?.addEventListener('abort', cancel, { once: true });
  if (init.signal?.aborted) {
    cancel();
  }
  const finish = () => {
    clearTimeout(timer);
    init.signal?.removeEventListener('abort', cancel);
  };
  const exchange = (response: Response): Exchange => ({
    response,
    read: async (reader) => {
      try {
        return await untilAborted(controller.signal, reader(response));
      } catch (error) {
        throw controller.signal.aborted ? unreadableError() : error;
      } finally {
        finish();
      }
    },
  });
  let response: Response;
  try {
    response = await fetch(path, {
      ...init,
      method,
      headers,
      credentials: 'include',
      signal: controller.signal,
    });
  } catch {
    finish();
    return unreadableError();
  }
  const current = exchange(response);
  return response.ok ? current : toApiError(current);
}

function untilAborted<T>(signal: AbortSignal, work: Promise<T>): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    const onAbort = () => reject(new DOMException('aborted', 'AbortError'));
    if (signal.aborted) {
      onAbort();
    }
    signal.addEventListener('abort', onAbort, { once: true });
    work.then(resolve, reject).finally(() => signal.removeEventListener('abort', onAbort));
  });
}

async function toApiError(exchange: Exchange): Promise<ApiError> {
  const { response } = exchange;
  let body: unknown;
  try {
    body = await exchange.read((value) => value.json());
  } catch {
    return unreadableError();
  }
  if (!isErrorBody(body)) {
    return unreadableError();
  }
  if (LOGGED_STATUSES.has(response.status)) {
    logClientBug(body.code, response.headers.get('X-Request-Id'));
  }
  return new ApiError({
    status: response.status,
    code: isErrorCode(body.code) ? body.code : null,
    message: body.message,
    fieldErrors: body.fieldErrors,
  });
}

function logClientBug(code: string, requestId: string | null): void {
  globalThis.console.error(`[api] ${code}`, requestId);
}

function unreadableError(): ApiError {
  return new ApiError({ status: 0, code: null, message: '', fieldErrors: [] });
}

type ErrorBody = { code: string; message: string; fieldErrors: FieldError[] };

function isErrorBody(value: unknown): value is ErrorBody {
  return (
    typeof value === 'object' &&
    value !== null &&
    'code' in value &&
    typeof value.code === 'string' &&
    'message' in value &&
    typeof value.message === 'string' &&
    'fieldErrors' in value &&
    Array.isArray(value.fieldErrors) &&
    value.fieldErrors.every(isFieldError)
  );
}

function isFieldError(value: unknown): value is FieldError {
  return (
    typeof value === 'object' &&
    value !== null &&
    'field' in value &&
    typeof value.field === 'string' &&
    'message' in value &&
    typeof value.message === 'string'
  );
}

function readCookie(name: string): string | null {
  const prefix = `${name}=`;
  const entry = document.cookie.split('; ').find((part) => part.startsWith(prefix));
  return entry === undefined ? null : decodeURIComponent(entry.slice(prefix.length));
}

function currentPath(): string {
  return window.location.pathname + window.location.search;
}

function readJson<T>(response: Response): Promise<T> {
  return response.json();
}
