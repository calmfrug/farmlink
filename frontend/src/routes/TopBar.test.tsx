import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { setNavigator } from '../api/client';
import { meQueryKey } from '../api/queryClient';
import {
  currentLocation,
  flushQueryNotifications,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
  type Session,
} from '../testing/session';
import { AppRoutes } from './AppRoutes';

function loggingOut(): ApiHandler {
  let loggedOut = false;
  return ({ method, url }) => {
    if (method === 'POST' && url === '/api/auth/logout') {
      loggedOut = true;
      return Promise.resolve(new Response(null, { status: 204 }));
    }
    if (loggedOut && url === '/api/members/me') {
      return Promise.resolve(json(401, { code: 'UNAUTHORIZED', message: '', fieldErrors: [] }));
    }
    return undefined;
  };
}

function enter(path: string, session: Session, handle: ApiHandler) {
  return renderAt({ path, session, routes: <AppRoutes />, handle });
}

async function clickLogout() {
  const nav = await screen.findByRole('navigation', { name: '주 메뉴' });
  await userEvent.click(await within(nav).findByRole('button', { name: '로그아웃' }));
}

describe('상단 바 로그아웃', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-02] Given 로그인 상태, When 상단 바 [로그아웃] 클릭, Then POST /api/auth/logout 뒤 캐시가 비고 GET /api/auth/csrf를 부르고 /jobs로 이동한다', async () => {
    const { client, fetchMock } = enter('/my', 'USER', loggingOut());
    client.setQueryData(['jobs', 'mine', {}], { content: [] });

    await clickLogout();

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    await waitFor(() => {
      const requests = requestsOf(fetchMock);
      const logout = requests.indexOf('POST /api/auth/logout');
      expect(logout).toBeGreaterThan(-1);
      expect(requests.lastIndexOf('GET /api/auth/csrf')).toBeGreaterThan(logout);
    });
    expect(client.getQueryData(['jobs', 'mine', {}])).toBeUndefined();
    expect(client.getQueryData(meQueryKey)).toBeNull();
    expect(await screen.findByRole('link', { name: '로그인' })).toBeVisible();
  });

  it('(ID 없음) Given 로그인 상태 ADMIN이 /admin에 있음, When [로그아웃] 뒤 me 재조회가 401, Then /login?next=로 이동하지 않고 /jobs에 비로그인 상태다', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    const { client } = enter('/admin', 'ADMIN', loggingOut());

    await clickLogout();
    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    await act(() => client.invalidateQueries({ queryKey: meQueryKey }));
    await flushQueryNotifications();

    expect(currentLocation()).toBe('/jobs');
    expect(navigate).not.toHaveBeenCalled();
    expect(screen.getByRole('link', { name: '로그인' })).toBeVisible();
  });

  it('(ID 없음) Given 로그아웃 API가 500, When [로그아웃] 클릭, Then 토스트에 5xx 문구가 보이고 로그인 상태로 머문다 (3절 5xx 행)', async () => {
    enter('/my', 'USER', ({ method, url }) =>
      method === 'POST' && url === '/api/auth/logout'
        ? Promise.resolve(json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }))
        : undefined,
    );

    await clickLogout();

    expect(await screen.findByRole('alert')).toHaveTextContent(
      '일시적인 오류입니다. 잠시 후 다시 시도해 주세요.',
    );
    expect(currentLocation()).toBe('/my');
    expect(screen.getByRole('button', { name: '로그아웃' })).toBeVisible();
  });
});
