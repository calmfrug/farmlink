import { afterEach, describe, expect, it, vi } from 'vitest';
import swSource from '../../public/sw.js?raw';

type Listener = (event: unknown) => void;

type SwWindow = {
  postMessage: (message: unknown, transfer?: Transferable[]) => void;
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

async function flushMicrotasks(): Promise<void> {
  for (let index = 0; index < 10; index++) {
    await Promise.resolve();
  }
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
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[NOT-07] Given 열린 창이 답하면, When notificationclick 처리, Then 이동 메시지를 포트와 함께 보내고 답 전에는 포커스하지 않으며 답 뒤에 포커스한다', async () => {
    const order: string[] = [];
    const transferred: Transferable[] = [];
    const postMessage = vi.fn((message: unknown, transfer?: Transferable[]) => {
      order.push(`message:${JSON.stringify(message)}`);
      for (const port of transfer ?? []) {
        transferred.push(port);
      }
    });
    const focus = vi.fn(() => {
      order.push('focus');
      return Promise.resolve(null);
    });
    const openWindow = vi.fn(() => Promise.resolve(null));
    const clients: Clients = {
      matchAll: vi.fn(() => Promise.resolve([{ postMessage, focus }])),
      openWindow,
    };

    const click = listenerOf(await loadServiceWorker(clients), 'notificationclick');
    const close = vi.fn();
    const opened = waitUntilOf();
    click({
      waitUntil: opened.waitUntil,
      notification: { close, data: { url: '/my/notifications' } },
    });
    await flushMicrotasks();

    expect(close).toHaveBeenCalledTimes(1);
    expect(clients.matchAll).toHaveBeenCalledWith({
      type: 'window',
      includeUncontrolled: true,
    });
    expect(postMessage).toHaveBeenCalledTimes(1);
    expect(postMessage.mock.calls[0][0]).toEqual({
      type: 'open-notification',
      url: '/my/notifications',
    });
    expect(transferred).toHaveLength(1);
    expect(focus).not.toHaveBeenCalled();
    expect(order).toEqual(['message:{"type":"open-notification","url":"/my/notifications"}']);

    const replyPort = transferred[0];
    if (!(replyPort instanceof MessagePort)) {
      throw new Error('전달된 포트가 없습니다.');
    }
    replyPort.postMessage({ ok: true });
    await opened.settled();

    expect(focus).toHaveBeenCalledTimes(1);
    expect(openWindow).not.toHaveBeenCalled();
    expect(order).toEqual([
      'message:{"type":"open-notification","url":"/my/notifications"}',
      'focus',
    ]);
  });

  it('[NOT-07] Given 열린 창이 0.5초 안에 답하지 않으면, When notificationclick 처리, Then 새 창을 열고 포커스하지 않는다', async () => {
    const postMessage = vi.fn();
    const focus = vi.fn(() => Promise.resolve(null));
    const openWindow = vi.fn(() => Promise.resolve(null));
    const clients: Clients = {
      matchAll: vi.fn(() => Promise.resolve([{ postMessage, focus }])),
      openWindow,
    };

    const click = listenerOf(await loadServiceWorker(clients), 'notificationclick');
    vi.useFakeTimers();
    const opened = waitUntilOf();
    click({
      waitUntil: opened.waitUntil,
      notification: { close: vi.fn(), data: { url: '/my/notifications' } },
    });
    await flushMicrotasks();
    expect(postMessage).toHaveBeenCalledTimes(1);

    await vi.advanceTimersByTimeAsync(499);
    expect(openWindow).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(1);
    await opened.settled();

    expect(openWindow).toHaveBeenCalledWith('/my/notifications');
    expect(focus).not.toHaveBeenCalled();
  });

  it('[NOT-07] Given 열린 창이 없으면, When notificationclick 처리, Then 새 창을 연다', async () => {
    const clientsWithoutWindow = emptyClients();
    const click = listenerOf(await loadServiceWorker(clientsWithoutWindow), 'notificationclick');
    const opened = waitUntilOf();
    click({
      waitUntil: opened.waitUntil,
      notification: { close: vi.fn(), data: { url: '/my/notifications' } },
    });
    await opened.settled();

    expect(clientsWithoutWindow.openWindow).toHaveBeenCalledWith('/my/notifications');
  });

  it('[NOT-07] Given 열린 창의 postMessage가 예외를 던지면, When notificationclick 처리, Then 새 창을 열고 포커스하지 않는다', async () => {
    const postMessage = vi.fn(() => {
      throw new TypeError('닫힌 창');
    });
    const focus = vi.fn(() => Promise.resolve(null));
    const openWindow = vi.fn(() => Promise.resolve(null));
    const clients: Clients = {
      matchAll: vi.fn(() => Promise.resolve([{ postMessage, focus }])),
      openWindow,
    };

    const click = listenerOf(await loadServiceWorker(clients), 'notificationclick');
    const opened = waitUntilOf();
    click({
      waitUntil: opened.waitUntil,
      notification: { close: vi.fn(), data: { url: '/my/notifications' } },
    });
    await opened.settled();

    expect(openWindow).toHaveBeenCalledWith('/my/notifications');
    expect(focus).not.toHaveBeenCalled();
  });
});
