import { afterEach, describe, expect, it, vi } from 'vitest';
import swSource from '../../public/sw.js?raw';

type Listener = (event: unknown) => void;

type SwWindow = {
  navigate: (url: string) => Promise<unknown>;
  focus: () => Promise<unknown>;
};

type Clients = {
  matchAll: (options: { type: string; includeUncontrolled: boolean }) => Promise<SwWindow[]>;
  openWindow: (url: string) => Promise<unknown>;
};

type ShowNotification = (
  title: string,
  options: {
    body: string;
    tag: string | undefined;
    icon: string;
    data: { url: string };
  },
) => Promise<void>;

let moduleCount = 0;

async function loadServiceWorker(
  clients: Clients,
  showNotification: ShowNotification = vi.fn(() => Promise.resolve()),
): Promise<Map<string, Listener>> {
  const listeners = new Map<string, Listener>();
  vi.stubGlobal('addEventListener', (type: string, listener: Listener) => {
    listeners.set(type, listener);
  });
  vi.stubGlobal('clients', clients);
  vi.stubGlobal('registration', { showNotification });
  moduleCount += 1;
  const url = `data:text/javascript;charset=utf-8,${encodeURIComponent(swSource)}#${moduleCount}`;
  await import(url);
  return listeners;
}

function waitUntilOf() {
  const promises: Promise<unknown>[] = [];
  return {
    waitUntil: (promise: Promise<unknown>) => {
      promises.push(promise);
    },
    settled: async () => {
      expect(promises).toHaveLength(1);
      await Promise.all(promises);
    },
  };
}

function listenerOf(listeners: Map<string, Listener>, type: string): Listener {
  const listener = listeners.get(type);
  if (listener === undefined) {
    throw new Error(`${type} 리스너가 없습니다.`);
  }
  return listener;
}

function emptyClients(): Clients {
  return {
    matchAll: vi.fn(() => Promise.resolve([])),
    openWindow: vi.fn(() => Promise.resolve(null)),
  };
}

describe('서비스 워커 push', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[NOT-07] Given 서비스 워커의 push 이벤트 데이터, When 처리, Then showNotification이 그 값으로 한 번 불리고 데이터가 비어도 불린다', async () => {
    const showNotification = vi.fn<ShowNotification>(() => Promise.resolve());
    const push = listenerOf(await loadServiceWorker(emptyClients(), showNotification), 'push');

    const full = waitUntilOf();
    push({
      waitUntil: full.waitUntil,
      data: {
        json: () => ({
          title: 'farmlink',
          body: '지원이 수락되었어요.',
          tag: 'notification-7',
          url: '/my/notifications',
        }),
      },
    });
    await full.settled();

    expect(showNotification).toHaveBeenNthCalledWith(1, 'farmlink', {
      body: '지원이 수락되었어요.',
      tag: 'notification-7',
      icon: '/icons/icon-192.png',
      data: { url: '/my/notifications' },
    });

    const empty = waitUntilOf();
    push({ waitUntil: empty.waitUntil });
    await empty.settled();

    expect(showNotification).toHaveBeenNthCalledWith(2, 'farmlink', {
      body: '새 알림이 있어요.',
      tag: undefined,
      icon: '/icons/icon-192.png',
      data: { url: '/my/notifications' },
    });

    const broken = waitUntilOf();
    push({
      waitUntil: broken.waitUntil,
      data: {
        json: () => {
          throw new SyntaxError('JSON 아님');
        },
      },
    });
    await broken.settled();

    expect(showNotification).toHaveBeenNthCalledWith(3, 'farmlink', {
      body: '새 알림이 있어요.',
      tag: undefined,
      icon: '/icons/icon-192.png',
      data: { url: '/my/notifications' },
    });

    const partial = waitUntilOf();
    push({
      waitUntil: partial.waitUntil,
      data: { json: () => ({ body: '본문만 있어요.' }) },
    });
    await partial.settled();

    expect(showNotification).toHaveBeenNthCalledWith(4, 'farmlink', {
      body: '본문만 있어요.',
      tag: undefined,
      icon: '/icons/icon-192.png',
      data: { url: '/my/notifications' },
    });
  });
});

describe('서비스 워커 notificationclick', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[NOT-07] Given notificationclick과 열린 창이 있는 경우와 없는 경우, When 처리, Then 각각 그 창을 옮겨 포커스하거나 새 창을 연다', async () => {
    const order: string[] = [];
    const navigate = vi.fn((url: string) => {
      order.push(`navigate:${url}`);
      return Promise.resolve(null);
    });
    const focus = vi.fn(() => {
      order.push('focus');
      return Promise.resolve(null);
    });
    const openWindow = vi.fn((url: string) => {
      order.push(`open:${url}`);
      return Promise.resolve(null);
    });
    const clients: Clients = {
      matchAll: vi.fn(() => Promise.resolve([{ navigate, focus }])),
      openWindow,
    };

    const click = listenerOf(await loadServiceWorker(clients), 'notificationclick');
    const close = vi.fn();
    const opened = waitUntilOf();
    click({
      waitUntil: opened.waitUntil,
      notification: { close, data: { url: '/my/notifications' } },
    });
    await opened.settled();

    expect(close).toHaveBeenCalledTimes(1);
    expect(clients.matchAll).toHaveBeenCalledWith({
      type: 'window',
      includeUncontrolled: true,
    });
    expect(navigate).toHaveBeenCalledWith('/my/notifications');
    expect(focus).toHaveBeenCalledTimes(1);
    expect(openWindow).not.toHaveBeenCalled();
    expect(order).toEqual(['navigate:/my/notifications', 'focus']);

    const clientsWithoutWindow = emptyClients();
    const noWindowClick = listenerOf(
      await loadServiceWorker(clientsWithoutWindow),
      'notificationclick',
    );
    const noWindowWait = waitUntilOf();
    noWindowClick({
      waitUntil: noWindowWait.waitUntil,
      notification: { close, data: { url: '/my/notifications' } },
    });
    await noWindowWait.settled();

    expect(clientsWithoutWindow.openWindow).toHaveBeenCalledWith('/my/notifications');

    const rejectedNavigate = vi.fn(() => Promise.reject(new TypeError('제어하지 않는 창')));
    const rejectedFocus = vi.fn(() => Promise.resolve(null));
    const rejectedClients: Clients = {
      matchAll: vi.fn(() =>
        Promise.resolve([{ navigate: rejectedNavigate, focus: rejectedFocus }]),
      ),
      openWindow: vi.fn(() => Promise.resolve(null)),
    };
    const rejectedClick = listenerOf(await loadServiceWorker(rejectedClients), 'notificationclick');
    const rejectedWait = waitUntilOf();
    rejectedClick({
      waitUntil: rejectedWait.waitUntil,
      notification: { close, data: { url: '/my/notifications' } },
    });
    await rejectedWait.settled();

    expect(rejectedFocus).not.toHaveBeenCalled();
    expect(rejectedClients.openWindow).toHaveBeenCalledWith('/my/notifications');
  });

  it('[NOT-07] Given navigate가 새 창을 돌려줌, When notificationclick 처리, Then 새 창의 focus만 한 번 부른다', async () => {
    const oldFocus = vi.fn(() => Promise.resolve(null));
    const newFocus = vi.fn(() => Promise.resolve(null));
    const navigated = { navigate: vi.fn(() => Promise.resolve(null)), focus: newFocus };
    const client = {
      navigate: vi.fn((url: string) => {
        expect(url).toBe('/my/notifications');
        return Promise.resolve(navigated);
      }),
      focus: oldFocus,
    };
    const clients: Clients = {
      matchAll: vi.fn(() => Promise.resolve([client])),
      openWindow: vi.fn(() => Promise.resolve(null)),
    };

    const click = listenerOf(await loadServiceWorker(clients), 'notificationclick');
    const opened = waitUntilOf();
    click({
      waitUntil: opened.waitUntil,
      notification: { close: vi.fn(), data: { url: '/my/notifications' } },
    });
    await opened.settled();

    expect(oldFocus).not.toHaveBeenCalled();
    expect(newFocus).toHaveBeenCalledTimes(1);
    expect(clients.openWindow).not.toHaveBeenCalled();
  });
});
