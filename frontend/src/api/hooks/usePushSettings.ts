import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useAuth } from '../../auth/useAuth';
import { useToast, type ToastApi } from '../../components/Toast';
import { errorView } from '../../lib/errors';
import {
  getDevicePushSubscription,
  readPushDeviceState,
  subscribePush,
  subscriptionRequest,
  unsubscribePush,
  type PushDeviceState,
} from '../../lib/push';
import { pushSupport } from '../../lib/pushSupport';
import { ApiError, api } from '../client';
import type { components } from '../schema';

export type NotificationSetting = components['schemas']['NotificationSetting'];
export type NotificationSettingUpdateRequest =
  components['schemas']['NotificationSettingUpdateRequest'];
export type PushPublicKey = components['schemas']['PushPublicKey'];
export type PushSubscriptionRequest = components['schemas']['PushSubscriptionRequest'];
export type PushUnsubscribeRequest = components['schemas']['PushUnsubscribeRequest'];

export const pushSettingQueryKey = ['push', 'setting'] as const;
export const pushPublicKeyQueryKey = ['push', 'publicKey'] as const;
export const pushDeviceQueryKey = ['push', 'device'] as const;

const JSON_HEADERS = { 'Content-Type': 'application/json' };

export function useNotificationSetting() {
  return useQuery({
    queryKey: pushSettingQueryKey,
    queryFn: () => api<NotificationSetting>('/api/members/me/notification-setting'),
    enabled: pushSupport(),
  });
}

export function usePushPublicKey() {
  return useQuery({
    queryKey: pushPublicKeyQueryKey,
    queryFn: () => api<PushPublicKey>('/api/push/public-key'),
    enabled: pushSupport(),
  });
}

function useSignedInMemberId(): number | null {
  const auth = useAuth();
  return auth.status === 'member' && auth.me.id !== undefined ? auth.me.id : null;
}

export function usePushDeviceState() {
  const memberId = useSignedInMemberId();
  return useQuery<PushDeviceState>({
    queryKey: [...pushDeviceQueryKey, memberId],
    queryFn: () =>
      memberId === null
        ? Promise.resolve({ permission: 'default', subscribed: false })
        : readPushDeviceState(memberId),
    enabled: pushSupport() && memberId !== null,
    refetchOnWindowFocus: true,
  });
}

function showActionError(toast: ToastApi, error: unknown): void {
  if (error instanceof ApiError && error.status === 401) {
    return;
  }
  toast.show(errorView(error, 'action').message, 'error');
}

function invalidatePushState(client: ReturnType<typeof useQueryClient>): Promise<void> {
  return Promise.all([
    client.invalidateQueries({ queryKey: pushSettingQueryKey }),
    client.invalidateQueries({ queryKey: pushDeviceQueryKey }),
  ]).then(() => undefined);
}

async function updateSetting(pushEnabled: boolean): Promise<void> {
  const body: NotificationSettingUpdateRequest = { pushEnabled };
  await api<NotificationSetting>('/api/members/me/notification-setting', {
    method: 'PATCH',
    headers: JSON_HEADERS,
    body: JSON.stringify(body),
  });
}

export type EnablePushVariables = {
  permission: Promise<NotificationPermission>;
  publicKey: string;
};

export function useEnablePush() {
  const client = useQueryClient();
  const toast = useToast();
  const memberId = useSignedInMemberId();
  return useMutation({
    mutationFn: async ({ permission, publicKey }: EnablePushVariables) => {
      const result = await permission;
      if (result !== 'granted') {
        return false;
      }
      if (memberId === null) {
        return false;
      }
      const subscription = await subscribePush(publicKey, memberId);
      try {
        const body: PushSubscriptionRequest = subscriptionRequest(subscription);
        await api<NotificationSetting>('/api/push/subscriptions', {
          method: 'POST',
          headers: JSON_HEADERS,
          body: JSON.stringify(body),
        });
      } catch (error) {
        await unsubscribePush(subscription).catch(() => undefined);
        throw error;
      }
      await updateSetting(true);
      return true;
    },
    onSuccess: (changed) => {
      if (changed) {
        toast.show('푸시 알림을 켰어요');
      }
    },
    onError: (error) => showActionError(toast, error),
    onSettled: () => invalidatePushState(client),
  });
}

async function disableThisDevice(): Promise<void> {
  const subscription = await getDevicePushSubscription();
  if (subscription === null) {
    return;
  }
  const body: PushUnsubscribeRequest = { endpoint: subscription.endpoint };
  await api<null>('/api/push/subscriptions/unsubscribe', {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify(body),
  });
  await unsubscribePush(subscription);
}

function useDisable(disable: () => Promise<void>, message: string) {
  const client = useQueryClient();
  const toast = useToast();
  return useMutation({
    mutationFn: disable,
    onSuccess: () => toast.show(message),
    onError: (error) => showActionError(toast, error),
    onSettled: () => invalidatePushState(client),
  });
}

export function useDisablePushHere() {
  return useDisable(disableThisDevice, '이 기기의 푸시 알림을 껐어요');
}

export function useDisablePushEverywhere() {
  return useDisable(() => updateSetting(false), '모든 기기의 푸시 알림을 껐어요');
}
