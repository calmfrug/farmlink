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
import { removeDrafts } from '../../lib/draft';
import { getDevicePushSubscription, unsubscribePush } from '../../lib/push';
import { pushDeviceQueryKey, pushSettingQueryKey } from './usePushSettings';
import type { PushUnsubscribeRequest } from './usePushSettings';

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
    removeDrafts();
    void navigate('/jobs');
    client.setQueryData(meQueryKey, null);
    clearCacheExceptMe(client);
    await refreshCsrfIgnoringFailure();
  };
}

async function unsubscribeDeviceBeforeLogout(serverAllowed: boolean): Promise<void> {
  const subscription = await getDevicePushSubscription();
  if (subscription === null) {
    return;
  }
  if (serverAllowed) {
    const body: PushUnsubscribeRequest = { endpoint: subscription.endpoint };
    await api<null>('/api/push/subscriptions/unsubscribe', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    }).catch(() => undefined);
  }
  await unsubscribePush(subscription).catch(() => undefined);
}

export function useLogout() {
  const client = useQueryClient();
  const endSession = useEndSession();
  return useMutation({
    mutationFn: async () => {
      beginSessionEnd();
      const me = client.getQueryData<unknown>(meQueryKey);
      await unsubscribeDeviceBeforeLogout(!isMe(me) || me.passwordChangeRequired !== true);
      return api<null>('/api/auth/logout', { method: 'POST' });
    },
    onSuccess: endSession,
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
    mutationFn: (body: SignupRequest) => api<unknown>('/api/auth/signup', postJson(body)),
  });
}

export function useRequestPasswordReset() {
  return useMutation({
    mutationFn: (body: PasswordResetRequest) =>
      api<unknown>('/api/auth/password-reset-request', postJson(body)),
  });
}
