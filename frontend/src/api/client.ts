import type { QueryClient } from '@tanstack/react-query';
import { ApiError, isErrorCode, type FieldError } from './apiError';
import { clearSession } from './queryClient';
import type { components } from './schema';

export { ApiError, type ErrorCode, type FieldError } from './apiError';

export type CsrfTokenInfo = components['schemas']['CsrfTokenInfo'];

type Navigate = (to: string) => void;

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

export function currentSessionGeneration(): number {
  return sessionGeneration;
}

export function isSessionCurrent(startedIn: number): boolean {
  return !sessionEnding && startedIn === sessionGeneration;
}

export function redirectToLogin(client?: QueryClient): void {
  clearSession(client);
  navigate(`/login?next=${encodeURIComponent(currentPath())}`);
}

export function redirectIfUnauthorized(error: unknown): void {
  if (error instanceof ApiError && error.status === 401) {
    redirectToLogin();
  }
}

export function refreshCsrf(): Promise<CsrfTokenInfo> {
  return api<CsrfTokenInfo>('/api/auth/csrf');
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase();
  const generation = sessionGeneration;
  let result = await send(path, init, method);
  if (
    result instanceof ApiError &&
    result.code === 'CSRF_INVALID' &&
    MUTATING_METHODS.has(method)
  ) {
    await refreshCsrf();
    result = await send(path, init, method);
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
  if (result.status === 204) {
    return readJson<T>(new Response('null'));
  }
  return readJson<T>(result);
}

async function send(path: string, init: RequestInit, method: string): Promise<Response | ApiError> {
  const headers = new Headers(init.headers);
  const token = readCookie('XSRF-TOKEN');
  if (MUTATING_METHODS.has(method) && token !== null) {
    headers.set('X-XSRF-TOKEN', token);
  }
  let response: Response;
  try {
    response = await fetch(path, { ...init, method, headers, credentials: 'include' });
  } catch {
    return unreadableError();
  }
  return response.ok ? response : toApiError(response);
}

async function toApiError(response: Response): Promise<ApiError> {
  let body: unknown;
  try {
    body = await response.json();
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
