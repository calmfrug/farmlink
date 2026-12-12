import type { Me } from '../auth/AuthContext';

export function safeNext(next: string | null, fallback: string): string {
  if (next === null || !next.startsWith('/') || next.startsWith('//') || next.startsWith('/\\')) {
    return fallback;
  }
  return next;
}

export function homePath(me: Me | null): string {
  return me?.memberType === 'ADMIN' ? '/admin' : '/jobs';
}
