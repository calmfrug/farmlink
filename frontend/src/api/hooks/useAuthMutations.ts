import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import { isMe, type Me } from '../../auth/AuthContext';
import {
  api,
  beginSessionEnd,
  finishSessionEnd,
  redirectIfUnauthorized,
  refreshCsrf,
} from '../client';
import { clearCacheExceptMe, meQueryKey } from '../queryClient';
import type { components } from '../schema';

export type LoginRequest = components['schemas']['LoginRequest'];
export type SignupRequest = components['schemas']['SignupRequest'];
export type PasswordResetRequest = components['schemas']['PasswordResetRequest'];

function postJson(body: LoginRequest | SignupRequest | PasswordResetRequest): RequestInit {
  return {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  };
}

async function postLogin(body: LoginRequest): Promise<Me> {
  const me = await api<unknown>('/api/auth/login', postJson(body));
  if (!isMe(me)) {
    throw new Error('POST /api/auth/login 응답에 memberType이 없습니다.');
  }
  return me;
}

function refreshCsrfIgnoringFailure(): Promise<unknown> {
  return refreshCsrf().catch(() => null);
}

export function useLogin() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: postLogin,
    onSuccess: async (me) => {
      clearCacheExceptMe(client);
      await refreshCsrfIgnoringFailure();
      client.setQueryData(meQueryKey, me);
    },
  });
}

export function useEndSession(): () => Promise<void> {
  const client = useQueryClient();
  const navigate = useNavigate();
  return async () => {
    void navigate('/jobs');
    client.setQueryData(meQueryKey, null);
    clearCacheExceptMe(client);
    await refreshCsrfIgnoringFailure();
  };
}

export function useLogout() {
  const endSession = useEndSession();
  return useMutation({
    mutationFn: () => {
      beginSessionEnd();
      return api<null>('/api/auth/logout', { method: 'POST' });
    },
    onSuccess: endSession,
    onError: redirectIfUnauthorized,
    onSettled: finishSessionEnd,
  });
}

export function useSignup() {
  return useMutation({
    mutationFn: (body: SignupRequest) => api<unknown>('/api/auth/signup', postJson(body)),
  });
}

export function useRequestPasswordReset() {
  return useMutation({
    mutationFn: (body: PasswordResetRequest) =>
      api<unknown>('/api/auth/password-reset-request', postJson(body)),
  });
}
