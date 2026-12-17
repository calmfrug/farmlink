import { vi } from 'vitest';

export type FakePushSubscription = {
  endpoint: string;
  toJSON: () => { endpoint: string; keys: { p256dh: string; auth: string } };
  unsubscribe: () => Promise<boolean>;
};

export type PushFake = {
  permission: NotificationPermission;
  permissionAnswer: NotificationPermission;
  endpoint: string;
  keys: { p256dh: string; auth: string };
  subscription: FakePushSubscription | null;
  unsubscribeFails: boolean;
  unsubscribeGate: Promise<void> | null;
  getSubscriptionGate: Promise<void> | null;
  calls: {
    requestPermission: number;
    register: number;
    getRegistration: number;
    subscribe: number;
    getSubscription: number;
    unsubscribe: number;
  };
  subscribeOptions: PushSubscriptionOptionsInit[];
  registerUrls: string[];
  requestPermission: () => Promise<NotificationPermission>;
  setRequestPermission: (impl: () => Promise<NotificationPermission>) => void;
};

export type PushFakeOptions = {
  permission?: NotificationPermission;
  permissionAnswer?: NotificationPermission;
  subscribed?: boolean;
  ownerId?: number | null;
  endpoint?: string;
  keys?: { p256dh: string; auth: string };
  serviceWorker?: boolean;
  pushManager?: boolean;
  notification?: boolean;
};

const DEFAULT_ENDPOINT = 'https://push.example.test/sub/device-1';
const DEFAULT_KEYS = { p256dh: 'p256dh-key', auth: 'auth-key' };
export const PUSH_MEMBER_ID_KEY = 'push.memberId';

export function installPushFake(options: PushFakeOptions = {}): PushFake {
  let permissionImpl: () => Promise<NotificationPermission> = () => {
    fake.permission = fake.permissionAnswer;
    return Promise.resolve(fake.permissionAnswer);
  };
  const fake: PushFake = {
    permission: options.permission ?? 'default',
    permissionAnswer: options.permissionAnswer ?? 'granted',
    endpoint: options.endpoint ?? DEFAULT_ENDPOINT,
    keys: options.keys ?? DEFAULT_KEYS,
    subscription: null,
    unsubscribeFails: false,
    unsubscribeGate: null,
    getSubscriptionGate: null,
    calls: {
      requestPermission: 0,
      register: 0,
      getRegistration: 0,
      subscribe: 0,
      getSubscription: 0,
      unsubscribe: 0,
    },
    subscribeOptions: [],
    registerUrls: [],
    requestPermission: () => {
      fake.calls.requestPermission += 1;
      return permissionImpl();
    },
    setRequestPermission: (impl) => {
      permissionImpl = impl;
    },
  };
  function makeSubscription(): FakePushSubscription {
    const endpoint = fake.endpoint;
    const keys = { ...fake.keys };
    const subscription: FakePushSubscription = {
      endpoint,
      toJSON: () => ({ endpoint, keys: { ...keys } }),
      unsubscribe: () => {
        fake.calls.unsubscribe += 1;
        const finish = (): Promise<boolean> => {
          if (fake.unsubscribeFails) {
            return Promise.reject(new Error('브라우저 구독 해지 실패'));
          }
          if (fake.subscription === subscription) {
            fake.subscription = null;
          }
          return Promise.resolve(true);
        };
        if (fake.unsubscribeGate !== null) {
          return fake.unsubscribeGate.then(finish);
        }
        return finish();
      },
    };
    return subscription;
  }
  const registration = {
    pushManager: {
      getSubscription: () => {
        fake.calls.getSubscription += 1;
        if (fake.getSubscriptionGate !== null) {
          return fake.getSubscriptionGate.then(() => fake.subscription);
        }
        return Promise.resolve(fake.subscription);
      },
      subscribe: (subscribeOptions: PushSubscriptionOptionsInit) => {
        fake.calls.subscribe += 1;
        fake.subscribeOptions.push(subscribeOptions);
        if (fake.subscription === null) {
          fake.subscription = makeSubscription();
        }
        return Promise.resolve(fake.subscription);
      },
    },
  };
  if (options.serviceWorker !== false) {
    Object.defineProperty(navigator, 'serviceWorker', {
      configurable: true,
      value: {
        register: (url: string) => {
          fake.calls.register += 1;
          fake.registerUrls.push(url);
          return Promise.resolve(registration);
        },
        ready: Promise.resolve(registration),
        getRegistration: () => {
          fake.calls.getRegistration += 1;
          return Promise.resolve(registration);
        },
        addEventListener: () => undefined,
        removeEventListener: () => undefined,
      },
    });
  }
  if (options.pushManager !== false) {
    vi.stubGlobal('PushManager', class PushManager {});
  }
  if (options.notification !== false) {
    vi.stubGlobal('Notification', {
      get permission() {
        return fake.permission;
      },
      requestPermission: () => fake.requestPermission(),
    });
  }
  if (options.subscribed === true) {
    fake.subscription = makeSubscription();
    const ownerId = options.ownerId === undefined ? 1 : options.ownerId;
    if (ownerId === null) {
      localStorage.removeItem(PUSH_MEMBER_ID_KEY);
    } else {
      localStorage.setItem(PUSH_MEMBER_ID_KEY, String(ownerId));
    }
  }
  return fake;
}

export function cleanupPushFake(): void {
  localStorage.removeItem(PUSH_MEMBER_ID_KEY);
  Reflect.deleteProperty(navigator, 'serviceWorker');
  vi.unstubAllGlobals();
}
