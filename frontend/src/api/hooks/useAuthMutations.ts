import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import { isMe, type Me } from '../../auth/AuthContext';
import {
  api,
  beginSessionEnd,
  finishSessionEnd,
  redirectIfUnauthorized,
  refreshCsrf,
  jsonRequest,
} from '../client';
import { clearCacheExceptMe, meQueryKey } from '../queryClient';
import type { components } from '../schema';
import { removeDrafts } from '../../lib/draft';
import { getDevicePushSubscription, unsubscribePush } from '../../lib/push';
import { pushDeviceQueryKey, pushSettingQueryKey } from './usePushSettings';

export type LoginRequest = components['schemas']['LoginRequest'];
export type SignupRequest = components['schemas']['SignupRequest'];
export type PasswordResetRequest = components['schemas']['PasswordResetRequest'];

async function postLogin(body: LoginRequest): Promise<Me> {
  const me = await api<unknown>('/api/auth/login', jsonRequest('POST', body));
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
    removeDrafts();
    void navigate('/jobs');
    client.setQueryData(meQueryKey, null);
    clearCacheExceptMe(client);
    await refreshCsrfIgnoringFailure();
  };
}

async function unsubscribeDevice(): Promise<void> {
  const subscription = await getDevicePushSubscription();
  if (subscription !== null) {
    await unsubscribePush(subscription).catch(() => undefined);
  }
}

export function useLogout() {
  const client = useQueryClient();
  const endSession = useEndSession();
  return useMutation({
    mutationFn: () => {
      beginSessionEnd();
      return api<null>('/api/auth/logout', { method: 'POST' });
    },
    onSuccess: async () => {
      await unsubscribeDevice();
      await endSession();
    },
    onError: (error) => {
      redirectIfUnauthorized(error);
      void client.invalidateQueries({ queryKey: pushSettingQueryKey });
      void client.invalidateQueries({ queryKey: pushDeviceQueryKey });
    },
    onSettled: finishSessionEnd,
  });
}

export function useSignup() {
  return useMutation({
    mutationFn: (body: SignupRequest) =>
      api<unknown>('/api/auth/signup', jsonRequest('POST', body)),
  });
}

export function useRequestPasswordReset() {
  return useMutation({
    mutationFn: (body: PasswordResetRequest) =>
      api<unknown>('/api/auth/password-reset-request', jsonRequest('POST', body)),
  });
}
