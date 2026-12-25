export const ERROR_CODES = [
  'INVALID_INPUT',
  'FILE_INVALID',
  'UNAUTHORIZED',
  'OTP_REQUIRED',
  'OTP_INVALID',
  'FORBIDDEN',
  'CSRF_INVALID',
  'ACCOUNT_SUSPENDED',
  'TEMPORARY_PASSWORD_EXPIRED',
  'PASSWORD_CHANGE_REQUIRED',
  'OTP_SETUP_REQUIRED',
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
  'PHOTO_QUOTA',
  'TOO_MANY_ROWS',
  'ACCEPT_CANCEL_LIMIT',
  'ATTENDANCE_UNCHECKED',
  'ATTENDANCE_AWAITING_POSTER',
  'PAYLOAD_TOO_LARGE',
  'UNSUPPORTED_MEDIA_TYPE',
  'LOGIN_LOCKED',
  'PASSWORD_LOCKED',
  'DAILY_LIMIT',
  'SIGNUP_LIMIT',
  'TOO_MANY_UPLOADS',
  'TOO_MANY_REQUESTS',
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

export function isStaleOrUnknown(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    (error.status === 409 || error.status === 404 || error.status === 0)
  );
}

export function isErrorCode(value: string): value is ErrorCode {
  return ERROR_CODES.some((code) => code === value);
}
