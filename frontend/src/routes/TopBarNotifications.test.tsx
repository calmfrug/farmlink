import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  GoBackButton,
  json,
  memberOf,
  renderAt,
  requestsOf,
  type ApiHandler,
  type Session,
} from '../testing/session';
import { AppLayout } from './AppLayout';

const UNREAD = 'GET /api/notifications/unread-count';

const routes = (
  <Routes>
    <Route element={<AppLayout />}>
      <Route path="*" element={<GoBackButton to="/other" />} />
    </Route>
  </Routes>
);

function unread(count: number): ApiHandler {
  return ({ method, url }) =>
    method === 'GET' && url === '/api/notifications/unread-count'
      ? Promise.resolve(json(200, { count }))
      : undefined;
}

function enter(session: Session, handle?: ApiHandler) {
  return renderAt({ path: '/jobs', session, routes, handle });
}

async function menu() {
  return within(await screen.findByRole('navigation', { name: '주 메뉴' }));
}

async function notificationLink(): Promise<HTMLElement> {
  return (await menu()).findByRole('link', { name: /^알림/ });
}

function unreadRequests(fetchMock: Parameters<typeof requestsOf>[0]): number {
  return requestsOf(fetchMock).filter((request) => request === UNREAD).length;
}

describe('상단 바 알림 배지', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[NOT-01] Given count 3, When USER로 상단 바 렌더, Then [알림] 옆에 3이 보인다', async () => {
    enter('USER', unread(3));

    const link = await notificationLink();
    expect(await within(link).findByText('3')).toBeVisible();
  });

  it('[NOT-01] Given count 0, When 렌더, Then 배지가 없다', async () => {
    const { fetchMock } = enter('USER', unread(0));
    const link = await notificationLink();

    await waitFor(() => expect(unreadRequests(fetchMock)).toBe(1));
    await act(() => new Promise<void>((resolve) => setTimeout(resolve, 0)));
    expect(link).toHaveAccessibleName('알림');
    expect(link).toHaveTextContent(/^$/);
  });

  it('[NOT-01] Given count 120, When 렌더, Then "99+"다', async () => {
    enter('USER', unread(120));

    const link = await notificationLink();
    expect(await within(link).findByText('99+')).toBeVisible();
  });

  it.each<Session>(['guest', 'ADMIN'])(
    '[NOT-01] Given %s, When 상단 바 렌더, Then [알림] 메뉴가 없고 unread-count를 요청하지 않는다',
    async (session) => {
      const { fetchMock } = enter(session, unread(3));

      const nav = await menu();
      await nav.findByRole(session === 'guest' ? 'link' : 'button', {
        name: session === 'guest' ? '로그인' : '관리자',
      });
      expect(nav.queryByRole('link', { name: /알림/ })).not.toBeInTheDocument();
      expect(unreadRequests(fetchMock)).toBe(0);
    },
  );

  it('[MEM-11] Given 비밀번호를 바꿔야 하는 USER, When 상단 바 렌더, Then [알림] 메뉴가 없고 unread-count를 요청하지 않는다', async () => {
    const { fetchMock } = enter('USER', (request) =>
      request.method === 'GET' && request.url === '/api/members/me'
        ? Promise.resolve(json(200, { ...memberOf('USER'), passwordChangeRequired: true }))
        : unread(3)(request),
    );
    const nav = await menu();

    await nav.findByRole('button', { name: '김농부' });
    expect(nav.queryByRole('link', { name: /알림/ })).not.toBeInTheDocument();
    expect(unreadRequests(fetchMock)).toBe(0);
  });

  it('[NOT-01] Given unread-count 조회 실패, When 렌더, Then 배지가 없고 오류 문구가 보이지 않는다', async () => {
    const { fetchMock } = enter('USER', ({ method, url }) =>
      method === 'GET' && url === '/api/notifications/unread-count'
        ? Promise.resolve(json(403, { code: 'FORBIDDEN', message: '', fieldErrors: [] }))
        : undefined,
    );
    const link = await notificationLink();

    await waitFor(() => expect(unreadRequests(fetchMock)).toBe(1));
    await act(() => new Promise<void>((resolve) => setTimeout(resolve, 0)));
    expect(link).toHaveAccessibleName('알림');
    expect(link).toHaveTextContent(/^$/);
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.queryByRole('region', { name: '알림' })).not.toBeInTheDocument();
  });

  it('[NOT-01] Given 상단 바가 보이는 상태, When 다른 경로로 이동, Then unread-count를 다시 요청한다', async () => {
    const { fetchMock } = enter('USER', unread(3));
    await waitFor(() => expect(unreadRequests(fetchMock)).toBe(1));

    await userEvent.click(screen.getByRole('button', { name: '주소 이동' }));

    await waitFor(() => expect(unreadRequests(fetchMock)).toBe(2));
  });

  it('[NOT-01] Given 상단 바가 보이는 상태, When 창이 포커스를 얻음(focus 이벤트), Then unread-count를 다시 요청한다', async () => {
    const { fetchMock } = enter('USER', unread(3));
    await waitFor(() => expect(unreadRequests(fetchMock)).toBe(1));

    act(() => {
      window.dispatchEvent(new Event('focus'));
    });

    await waitFor(() => expect(unreadRequests(fetchMock)).toBe(2));
  });

  it('[NOT-01] Given count 3, When 렌더, Then 링크 이름이 "알림 안 읽은 알림 3개"다', async () => {
    enter('USER', unread(3));

    expect(
      await (await menu()).findByRole('link', { name: '알림 안 읽은 알림 3개' }),
    ).toBeVisible();
  });

  it('[NOT-01] Given count 120, When 렌더, Then 링크 이름이 "알림 안 읽은 알림 99+개"다', async () => {
    enter('USER', unread(120));

    expect(
      await (await menu()).findByRole('link', { name: '알림 안 읽은 알림 99+개' }),
    ).toBeVisible();
  });
});
