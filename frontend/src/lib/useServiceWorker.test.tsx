import { screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { renderAt, type Session } from '../testing/session';
import { AppRoutes } from '../routes/AppRoutes';

function stubServiceWorker(register: () => Promise<void>) {
  Object.defineProperty(navigator, 'serviceWorker', {
    configurable: true,
    value: {
      register,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    },
  });
}

function stubPushSupport() {
  const requestPermission = vi.fn(() => Promise.resolve('granted'));
  vi.stubGlobal('PushManager', {});
  vi.stubGlobal('Notification', { requestPermission });
  return requestPermission;
}

function enter(session: Session) {
  renderAt({ path: '/', session, routes: <AppRoutes /> });
}

describe('서비스 워커 등록', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    Reflect.deleteProperty(navigator, 'serviceWorker');
  });

  it('[NOT-07] Given 로그인한 USER가 처음 화면을 엶, When 렌더, Then 서비스 워커 /sw.js를 한 번 등록하고 권한을 묻지 않는다', async () => {
    const register = vi.fn(() => Promise.resolve());
    stubServiceWorker(register);
    const requestPermission = stubPushSupport();

    enter('USER');

    await screen.findByRole('button', { name: '김농부' });
    await waitFor(() => expect(register).toHaveBeenCalledWith('/sw.js'));
    expect(register).toHaveBeenCalledTimes(1);
    expect(requestPermission).not.toHaveBeenCalled();
  });

  it.each<Session>(['ADMIN', 'guest'])(
    '[NOT-07] Given %s, When 렌더, Then 서비스 워커를 등록하지 않고 권한도 묻지 않는다',
    async (session) => {
      const register = vi.fn(() => Promise.resolve());
      stubServiceWorker(register);
      const requestPermission = stubPushSupport();

      enter(session);

      if (session === 'ADMIN') {
        await screen.findByRole('button', { name: '관리자' });
      } else {
        const nav = await screen.findByRole('navigation', { name: '주 메뉴' });
        expect(await screen.findByRole('link', { name: '로그인' })).toBeVisible();
        expect(nav).toBeVisible();
      }
      expect(register).not.toHaveBeenCalled();
      expect(requestPermission).not.toHaveBeenCalled();
    },
  );

  it('[NOT-07] Given 푸시를 못 쓰는 브라우저, When USER가 렌더, Then 서비스 워커를 등록하지 않는다', async () => {
    const register = vi.fn(() => Promise.resolve());
    stubServiceWorker(register);
    const requestPermission = vi.fn(() => Promise.resolve('granted'));
    vi.stubGlobal('Notification', { requestPermission });

    enter('USER');

    await screen.findByRole('button', { name: '김농부' });
    await waitFor(() => expect(register).not.toHaveBeenCalled());
    expect(requestPermission).not.toHaveBeenCalled();
  });

  it('[NOT-07] Given 서비스 워커 등록이 거절됨, When USER가 렌더, Then 화면이 그대로이고 거절을 처리한다', async () => {
    const register = vi.fn(() => Promise.reject(new Error('등록 실패')));
    stubServiceWorker(register);
    stubPushSupport();

    enter('USER');

    await screen.findByRole('button', { name: '김농부' });
    await waitFor(() => expect(register).toHaveBeenCalledWith('/sw.js'));
    await Promise.resolve();
    expect(screen.getByRole('button', { name: '김농부' })).toBeVisible();
  });
});
