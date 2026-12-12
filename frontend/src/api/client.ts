export const ERROR_CODES = [
  'INVALID_INPUT',
  'FILE_INVALID',
  'UNAUTHORIZED',
  'FORBIDDEN',
  'CSRF_INVALID',
  'ACCOUNT_SUSPENDED',
  'NOT_FOUND',
  'METHOD_NOT_ALLOWED',
  'INVALID_STATE',
  'CONFLICT_RETRY',
  'HEADCOUNT_FULL',
  'SCHEDULE_CONFLICT',
  'DUPLICATE',
  'BLOCKED',
  'WITHDRAW_BLOCKED',
  'REVIEW_WINDOW_CLOSED',
  'TOO_MANY_ROWS',
  'PAYLOAD_TOO_LARGE',
  'UNSUPPORTED_MEDIA_TYPE',
  'LOGIN_LOCKED',
  'INTERNAL_ERROR',
  'SERVICE_UNAVAILABLE',
] as const;

export type ErrorCode = (typeof ERROR_CODES)[number];

export type FieldError = { field: string; message: string };

export class ApiError extends Error {
  readonly status: number;
  readonly code: ErrorCode | null;
  readonly fieldErrors: readonly FieldError[];

  constructor(init: {
    status: number;
    code: ErrorCode | null;
    message: string;
    fieldErrors: readonly FieldError[];
  }) {
    super(init.message);
    this.name = 'ApiError';
    this.status = init.status;
    this.code = init.code;
    this.fieldErrors = init.fieldErrors;
  }
}

type Navigate = (to: string) => void;

export function setNavigator(next: Navigate): void {
  void next;
}

export function refreshCsrf(): Promise<unknown> {
  return Promise.resolve(null);
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch(path, init);
  return readJson<T>(response);
}

function readJson<T>(response: Response): Promise<T> {
  return response.json();
}
