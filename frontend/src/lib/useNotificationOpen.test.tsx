import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../routes/AppRoutes';
import {
  hasQuery,
  currentLocation,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../testing/session';
import { codeItem } from '../testing/codes';
import type { components } from '../api/schema';

vi.mock('./kakao', () => ({ loadKakaoMaps: vi.fn(() => Promise.resolve()) }));

const CODES: Record<string, components['schemas']['CodeItem'][]> = {
  '/api/codes/REGION': [codeItem('REGION', '47', '경북')],
  '/api/codes/CROP': [codeItem('CROP', 'FRUIT', '과수')],
  '/api/codes/WORK_TYPE': [codeItem('WORK_TYPE', 'HARVEST', '수확')],
};

function newJobApi(): ApiHandler {
  return ({ method, url }) => {
    const codes = CODES[url];
    if (method === 'GET' && codes !== undefined) {
      return Promise.resolve(json(200, codes));
    }
    return undefined;
  };
}

function notificationsApi(sent: string[] = []): ApiHandler {
  return ({ method, url }) => {
    if (method === 'GET' && hasQuery(url, '/api/notifications')) {
      sent.push(`GET ${url}`);
      return Promise.resolve(
        json(200, { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }),
      );
    }
    if (method === 'GET' && url === '/api/notifications/unread-count') {
      sent.push(`GET ${url}`);
      return Promise.resolve(json(200, { count: 0 }));
    }
    return undefined;
  };
}

function installMessageReceiver() {
  const container = new EventTarget();
  Object.defineProperty(navigator, 'serviceWorker', {
    configurable: true,
    value: container,
  });
  function emit(data: unknown, ports?: MessagePort[]): void {
    container.dispatchEvent(new MessageEvent('message', { data, ports }));
  }
  function send(data: unknown): Promise<boolean> {
    const channel = new MessageChannel();
    const answered = new Promise<boolean>((resolve) => {
      const timer = setTimeout(() => resolve(false), 100);
      channel.port1.onmessage = () => {
        clearTimeout(timer);
        resolve(true);
      };
    });
    emit(data, [channel.port2]);
    return answered.finally(() => {
      channel.port1.close();
      channel.port2.close();
    });
  }
  return { emit, send };
}

async function emitMessage(receiver: ReturnType<typeof installMessageReceiver>, data: unknown) {
  let answered = Promise.resolve(false);
  await act(async () => {
    answered = receiver.send(data);
    await Promise.resolve();
  });
  return answered;
}

describe('알림 이동 메시지', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    Reflect.deleteProperty(navigator, 'serviceWorker');
  });

  it('[NOT-07] Given 공고 작성 중, When 이동 메시지를 받으면, Then "작성을 그만할까요?"가 뜨고 [계속 쓰기] 뒤 입력값이 남으며 답을 보낸다', async () => {
    const receiver = installMessageReceiver();
    const user = userEvent.setup();
    renderAt({ path: '/jobs/new', session: 'USER', routes: <AppRoutes />, handle: newJobApi() });
    const title = await screen.findByLabelText('제목');
    await user.type(title, '사과 수확');

    const answer = await emitMessage(receiver, {
      type: 'open-notification',
      url: '/my/notifications',
    });

    expect(answer).toBe(true);
    const dialog = await screen.findByRole('alertdialog', { name: '작성을 그만할까요?' });
    await user.click(within(dialog).getByRole('button', { name: '계속 쓰기' }));
    expect(currentLocation()).toBe('/jobs/new');
    expect(screen.getByLabelText('제목')).toHaveValue('사과 수확');
  });

  it('[NOT-07] Given 작성 중이 아닌 화면, When 이동 메시지를 받으면, Then /my/notifications로 옮긴다', async () => {
    const receiver = installMessageReceiver();
    renderAt({ path: '/', session: 'USER', routes: <AppRoutes />, handle: notificationsApi() });

    await screen.findByRole('navigation', { name: '주 메뉴' });
    await emitMessage(receiver, { type: 'open-notification', url: '/my/notifications' });

    await waitFor(() => expect(currentLocation()).toBe('/my/notifications'));
  });

  it('[NOT-07] Given 이미 /my/notifications에 있으면, When 이동 메시지를 받으면, Then 알림 목록을 다시 조회한다', async () => {
    const receiver = installMessageReceiver();
    const sent: string[] = [];
    const { fetchMock } = renderAt({
      path: '/my/notifications',
      session: 'USER',
      routes: <AppRoutes />,
      handle: notificationsApi(sent),
    });
    const listRequests = () =>
      requestsOf(fetchMock).filter((request) => request.startsWith('GET /api/notifications?'));
    await waitFor(() => expect(listRequests()).toHaveLength(1));

    await emitMessage(receiver, { type: 'open-notification', url: '/my/notifications' });

    await waitFor(() => expect(listRequests()).toHaveLength(2));
    expect(currentLocation()).toBe('/my/notifications');
  });

  it('[NOT-07] Given 모르는 메시지, When 받으면, Then 무시하고 화면을 옮기지 않으며 포트로 답을 보내지 않는다', async () => {
    const receiver = installMessageReceiver();
    renderAt({ path: '/', session: 'USER', routes: <AppRoutes />, handle: notificationsApi() });
    await screen.findByRole('navigation', { name: '주 메뉴' });

    const answer = await emitMessage(receiver, { type: 'other', url: '/my/notifications' });
    expect(answer).toBe(false);
    await act(async () => {
      receiver.emit({ type: 'open-notification', url: 123 });
      await Promise.resolve();
    });

    expect(currentLocation()).toBe('/');
  });
});
