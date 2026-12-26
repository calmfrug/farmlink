import { useQuery, type QueryFunctionContext, type UseQueryResult } from '@tanstack/react-query';
import { createContext, type ReactNode } from 'react';
import {
  ApiError,
  api,
  currentSessionGeneration,
  isSessionCurrent,
  redirectToLogin,
  refreshCsrf,
} from '../api/client';
import { clearCacheExceptMe, csrfQueryKey, meQueryKey, resetGuestCache } from '../api/queryClient';
import type { components } from '../api/schema';
import { useDraftCleanup } from '../lib/useDraftCleanup';

type MemberMe = components['schemas']['MemberMe'];
export type MemberType = NonNullable<MemberMe['memberType']>;
export type Me = MemberMe & { memberType: MemberType };

export type Auth =
  | { status: 'loading' }
  | { status: 'error'; error: unknown; retry: () => void }
  | { status: 'guest' }
  | { status: 'member'; me: Me };

export const AuthContext = createContext<Auth | null>(null);

export function isMe(value: unknown): value is Me {
  return (
    typeof value === 'object' &&
    value !== null &&
    'memberType' in value &&
    (value.memberType === 'USER' || value.memberType === 'ADMIN')
  );
}

async function fetchMe({ client }: QueryFunctionContext): Promise<Me | null> {
  const generation = currentSessionGeneration();
  let body: unknown;
  try {
    body = await api<unknown>('/api/members/me');
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      const cached = client.getQueryData(meQueryKey);
      if (isMe(cached)) {
        if (!isSessionCurrent(generation)) {
          return cached;
        }
        redirectToLogin(client);
      }
      return null;
    }
    throw error;
  }
  if (!isMe(body)) {
    throw new Error('GET /api/members/me 응답에 memberType이 없습니다.');
  }
  const previous = client.getQueryData(meQueryKey);
  if (isMe(previous) && previous.id !== body.id) {
    clearCacheExceptMe(client);
  } else if (previous === null) {
    resetGuestCache(client);
  }
  return body;
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const csrf = useQuery({ queryKey: csrfQueryKey, queryFn: refreshCsrf, staleTime: Infinity });
  const me = useQuery({ queryKey: meQueryKey, queryFn: fetchMe, enabled: !csrf.isPending });
  useDraftCleanup(me.data?.id ?? null);

  return <AuthContext.Provider value={toAuth(me)}>{children}</AuthContext.Provider>;
}

function toAuth(me: UseQueryResult<Me | null>): Auth {
  if (me.data !== undefined) {
    return me.data === null ? { status: 'guest' } : { status: 'member', me: me.data };
  }
  switch (me.status) {
    case 'pending':
      return { status: 'loading' };
    case 'error':
      return { status: 'error', error: me.error, retry: () => void me.refetch() };
  }
}
