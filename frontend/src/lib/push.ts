import { pushSupport } from './pushSupport';

export type PushDeviceState = {
  permission: NotificationPermission;
  subscribed: boolean;
};

const PUSH_MEMBER_ID_KEY = 'push.memberId';

export function readPushMemberId(): string | null {
  try {
    return localStorage.getItem(PUSH_MEMBER_ID_KEY);
  } catch {
    return null;
  }
}

function writeStoredMemberId(memberId: number): void {
  try {
    localStorage.setItem(PUSH_MEMBER_ID_KEY, String(memberId));
  } catch {
    return;
  }
}

function clearStoredMemberId(): void {
  try {
    localStorage.removeItem(PUSH_MEMBER_ID_KEY);
  } catch {
    return;
  }
}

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

let pendingRelease: Promise<boolean> | null = null;

async function releaseSubscription(memberId: number, isCurrent: () => boolean): Promise<boolean> {
  try {
    const subscription = await getDevicePushSubscription();
    if (!isCurrent()) {
      return false;
    }
    if (subscription === null) {
      return false;
    }
    if (readPushMemberId() === String(memberId)) {
      return false;
    }
    await unsubscribePush(subscription).catch(() => undefined);
    return true;
  } catch {
    return false;
  }
}

export function releaseOtherMemberSubscription(
  memberId: number,
  isCurrent: () => boolean,
): Promise<boolean> {
  const previous = pendingRelease;
  const task = (
    previous === null
      ? releaseSubscription(memberId, isCurrent)
      : previous.then(() => releaseSubscription(memberId, isCurrent))
  ).catch(() => false);
  pendingRelease = task;
  void task.then(() => {
    if (pendingRelease === task) {
      pendingRelease = null;
    }
  });
  return task;
}

export async function subscribePush(
  publicKey: string,
  memberId: number,
): Promise<PushSubscription> {
  await navigator.serviceWorker.register('/sw.js');
  const registration = await navigator.serviceWorker.ready;
  while (pendingRelease !== null) {
    await pendingRelease;
  }
  const subscription = await registration.pushManager.subscribe({
    userVisibleOnly: true,
    applicationServerKey: publicKey,
  });
  writeStoredMemberId(memberId);
  return subscription;
}

export async function unsubscribePush(subscription: PushSubscription): Promise<void> {
  clearStoredMemberId();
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

export async function readPushDeviceState(memberId: number): Promise<PushDeviceState> {
  if (!pushSupport()) {
    return { permission: 'default', subscribed: false };
  }
  const subscription = await getDevicePushSubscription();
  const owner = readPushMemberId();
  return {
    permission: Notification.permission,
    subscribed: subscription !== null && owner === String(memberId),
  };
}
