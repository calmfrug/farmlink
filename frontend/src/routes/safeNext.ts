import type { Me } from '../auth/AuthContext';

const URL_STRIPPED_CHARS = /[\t\n\r]/;

export function safeNext(next: string | null, fallback: string): string {
  if (
    next === null ||
    !next.startsWith('/') ||
    next.startsWith('//') ||
    next.startsWith('/\\') ||
    URL_STRIPPED_CHARS.test(next)
  ) {
    return fallback;
  }
  return next;
}

export const PASSWORD_CHANGE_PATH = '/password-change';
export const OTP_SETUP_PATH = '/otp-setup';

export function homePath(me: Me): string {
  return me.memberType === 'ADMIN' ? '/admin' : '/jobs';
}
