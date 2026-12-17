import { pushSupport } from './pushSupport';

export type PushDeviceState = {
  permission: NotificationPermission;
  subscribed: boolean;
};

async function readRegistrationSubscription(): Promise<PushSubscription | null> {
  try {
    const registration = await navigator.serviceWorker.getRegistration();
    if (registration === undefined) {
      return null;
    }
    return await registration.pushManager.getSubscription();
  } catch {
    return null;
  }
}

export function getDevicePushSubscription(): Promise<PushSubscription | null> {
  if (!pushSupport()) {
    return Promise.resolve(null);
  }
  return readRegistrationSubscription();
}

export async function subscribePush(publicKey: string): Promise<PushSubscription> {
  await navigator.serviceWorker.register('/sw.js');
  const registration = await navigator.serviceWorker.ready;
  return registration.pushManager.subscribe({
    userVisibleOnly: true,
    applicationServerKey: publicKey,
  });
}

export async function unsubscribePush(subscription: PushSubscription): Promise<void> {
  await subscription.unsubscribe();
}

export function subscriptionRequest(subscription: PushSubscription): {
  endpoint: string;
  p256dh: string;
  auth: string;
} {
  const json = subscription.toJSON();
  const endpoint = json.endpoint ?? subscription.endpoint;
  const p256dh = json.keys?.p256dh;
  const auth = json.keys?.auth;
  if (endpoint === undefined || p256dh === undefined || auth === undefined) {
    throw new Error('푸시 구독에 endpoint, p256dh, auth가 없습니다.');
  }
  return { endpoint, p256dh, auth };
}

export async function readPushDeviceState(): Promise<PushDeviceState> {
  if (!pushSupport()) {
    return { permission: 'default', subscribed: false };
  }
  const subscription = await getDevicePushSubscription();
  return { permission: Notification.permission, subscribed: subscription !== null };
}
