import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api, setNavigator } from '../api/client';
import { meQueryKey } from '../api/queryClient';
import {
  type ErrorBody,
  currentLocation,
  flushQueryNotifications,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
  type Session,
} from '../testing/session';
import { AppLayout } from './AppLayout';
import { AppRoutes } from './AppRoutes';
import { RequireAuth } from './guards';

function loggingOut({ csrfAfterLogout = 200 } = {}): ApiHandler {
  let loggedOut = false;
  return ({ method, url }) => {
    if (method === 'POST' && url === '/api/auth/logout') {
      loggedOut = true;
      return Promise.resolve(new Response(null, { status: 204 }));
    }
    if (loggedOut && url === '/api/members/me') {
      return Promise.resolve(json(401, { code: 'UNAUTHORIZED', message: '', fieldErrors: [] }));
    }
    if (loggedOut && url === '/api/auth/csrf' && csrfAfterLogout !== 200) {
      return Promise.resolve(
        json(csrfAfterLogout, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
      );
    }
    return undefined;
  };
}

function deferred() {
  let resolve: (response: Response) => void = () => undefined;
  const promise = new Promise<Response>((done) => {
    resolve = done;
  });
  return { promise, resolve };
}

const UNAUTHORIZED = { code: 'UNAUTHORIZED', message: '', fieldErrors: [] } satisfies ErrorBody;

function csrfRequestsAfterLogout(requests: string[]): number {
  return requests
    .slice(requests.indexOf('POST /api/auth/logout') + 1)
    .filter((request) => request === 'GET /api/auth/csrf').length;
}

function busyFor(ms: number): number {
  const until = performance.now() + ms;
  let spins = 0;
  while (performance.now() < until) spins += 1;
  return spins;
}

function BusyRow() {
  return <li data-spins={busyFor(1)} />;
}

function SlowJobs() {
  return (
    <ul>
      {Array.from({ length: 20 }, (_, index) => (
        <BusyRow key={index} />
      ))}
    </ul>
  );
}

const slowJobsRoutes = (
  <Routes>
    <Route element={<AppLayout />}>
      <Route path="my" element={<RequireAuth />}>
        <Route index element={<p>내 정보</p>} />
      </Route>
      <Route path="jobs" element={<SlowJobs />} />
      <Route path="login" element={<p>로그인 화면</p>} />
    </Route>
  </Routes>
);

function enter(path: string, session: Session, handle: ApiHandler) {
  return renderAt({ path, session, routes: <AppRoutes />, handle });
}

function stubNarrowScreen() {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: true,
    media: query,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }));
}

async function clickLogout() {
  const nav = await screen.findByRole('navigation', { name: '주 메뉴' });
  await userEvent.click(await within(nav).findByRole('button', { name: /^(김농부|관리자)$/ }));
  await userEvent.click(await screen.findByRole('menuitem', { name: '로그아웃' }));
}

describe('상단 바 로그아웃', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    document.querySelectorAll('[data-astryx-live-region]').forEach((region) => region.remove());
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

  it.each<Session>(['USER', 'ADMIN'])(
    '[MEM-02] Given 로그인한 %s가 랜딩(/)에 있음, When 이름 메뉴의 [로그아웃] 클릭, Then POST /api/auth/logout 뒤 /jobs로 이동하고 비로그인 상태다',
    async (session) => {
      const { client, fetchMock } = enter('/', session, loggingOut());

      await clickLogout();

      await waitFor(() => expect(currentLocation()).toBe('/jobs'));
      expect(requestsOf(fetchMock)).toContain('POST /api/auth/logout');
      expect(client.getQueryData(meQueryKey)).toBeNull();
      expect(await screen.findByRole('link', { name: '로그인' })).toBeVisible();
    },
  );

  it.each(['/', '/jobs'])(
    '(ID 없음) Given 비로그인으로 %s에 있음, When 렌더, Then 상단 바 링크 순서가 일자리 찾기, 로그인, 가입으로 같다',
    async (path) => {
      enter(path, 'guest', () => undefined);
      const nav = await screen.findByRole('navigation', { name: '주 메뉴' });

      await waitFor(() =>
        expect(Array.from(nav.querySelectorAll('a'), (a) => a.textContent)).toEqual([
          'farmlink',
          '일자리 찾기',
          '로그인',
          '가입',
        ]),
      );
    },
  );

  it.each(['/', '/jobs'])(
    '(ID 없음) Given 좁은 화면의 비로그인으로 %s에 있음, When 렌더, Then 상단 바에는 로고와 [메뉴]만 있다',
    async (path) => {
      stubNarrowScreen();
      enter(path, 'guest', () => undefined);
      const nav = await screen.findByRole('navigation', { name: '주 메뉴' });

      expect(await within(nav).findByRole('button', { name: '메뉴' })).toBeVisible();
      expect(Array.from(nav.querySelectorAll('a'), (a) => a.textContent)).toEqual(['farmlink']);
    },
  );

  it('(ID 없음) Given 좁은 화면의 로그인 상태, When 전체 메뉴의 [로그아웃] 클릭, Then POST /api/auth/logout 뒤 /jobs로 이동하고 비로그인 상태다', async () => {
    HTMLDialogElement.prototype.showModal = function showModal() {
      this.setAttribute('open', '');
    };
    HTMLDialogElement.prototype.close = function close() {
      this.removeAttribute('open');
    };
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: true,
      media: query,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    }));
    const { fetchMock } = enter('/my', 'USER', loggingOut());

    const nav = await screen.findByRole('navigation', { name: '주 메뉴' });
    await userEvent.click(await within(nav).findByRole('button', { name: '메뉴' }));
    const list = within(await screen.findByRole('navigation', { name: '전체 메뉴' }));
    await userEvent.click(list.getByText('로그아웃'));

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    expect(requestsOf(fetchMock)).toContain('POST /api/auth/logout');
    await userEvent.click(await within(nav).findByRole('button', { name: '메뉴' }));
    expect(
      await within(await screen.findByRole('navigation', { name: '전체 메뉴' })).findByRole(
        'link',
        { name: '로그인' },
      ),
    ).toBeVisible();
  });

  it('(ID 없음) Given 로그인 상태, When [로그아웃] 뒤 화면이 자리 잡음, Then GET /api/auth/csrf는 로그아웃 뒤 정확히 1번이다 (6절 CSRF 토큰 처리 3번)', async () => {
    const { fetchMock } = enter('/my', 'USER', loggingOut());

    await clickLogout();
    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    await flushQueryNotifications();

    expect(csrfRequestsAfterLogout(requestsOf(fetchMock))).toBe(1);
  });

  it('(ID 없음) Given 로그아웃 뒤 GET /api/auth/csrf가 500, When [로그아웃] 클릭, Then /jobs에 비로그인 상태이고 오류 토스트가 없다 (6절 CSRF 토큰 처리 3번)', async () => {
    const logout = loggingOut({ csrfAfterLogout: 500 });
    const { client } = enter('/my', 'USER', (request) => {
      const isSessionRequest =
        request.url === '/api/members/me' || request.url.startsWith('/api/auth/');
      return isSessionRequest ? logout(request) : new Promise<Response>(() => undefined);
    });

    await clickLogout();

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    expect(await screen.findByRole('link', { name: '로그인' })).toBeVisible();
    await flushQueryNotifications();
    expect(client.getQueryData(meQueryKey)).toBeNull();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.queryByRole('region', { name: '알림' })).not.toBeInTheDocument();
  });

  it('(ID 없음) Given 로그인 상태 ADMIN이 /admin에 있음, When [로그아웃] 뒤 me 재조회가 401, Then /login?next=로 이동하지 않고 /jobs에 비로그인 상태다', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    const { client, visited } = enter('/admin', 'ADMIN', loggingOut());

    await clickLogout();
    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    await act(() => client.invalidateQueries({ queryKey: meQueryKey }));
    await flushQueryNotifications();

    expect(currentLocation()).toBe('/jobs');
    expect(visited.filter((location) => location.startsWith('/login'))).toEqual([]);
    expect(navigate).not.toHaveBeenCalled();
    expect(screen.getByRole('link', { name: '로그인' })).toBeVisible();
  });

  it('(ID 없음) Given 다른 조회가 진행 중, When [로그아웃]이 끝난 뒤 그 조회가 401, Then /login?next=로 이동하지 않고 /jobs에 비로그인 상태다 (6절 라우트 가드)', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    const slow = deferred();
    const logout = loggingOut();
    const { client, visited } = enter('/my', 'USER', (request) =>
      request.url === '/api/admin/batch/failed-dates' ? slow.promise : logout(request),
    );
    await screen.findByRole('navigation', { name: '주 메뉴' });
    const inFlight = client
      .fetchQuery({
        queryKey: ['slow'],
        queryFn: () => api('GET', '/api/admin/batch/failed-dates'),
      })
      .catch(() => null);

    await clickLogout();
    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    slow.resolve(json(401, UNAUTHORIZED));
    await act(() => inFlight);
    await flushQueryNotifications();

    expect(navigate).not.toHaveBeenCalled();
    expect(visited.filter((location) => location.startsWith('/login'))).toEqual([]);
    expect(currentLocation()).toBe('/jobs');
    expect(screen.getByRole('link', { name: '로그인' })).toBeVisible();
  });

  it('(ID 없음) Given 다른 조회가 진행 중, When [로그아웃] 응답 전에 그 조회가 401, Then /login?next=로 이동하지 않고 /jobs에 비로그인 상태다 (6절 라우트 가드)', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    const slow = deferred();
    const logoutAnswer = deferred();
    const { client, visited } = enter('/my', 'USER', ({ method, url }) => {
      if (url === '/api/admin/batch/failed-dates') {
        return slow.promise;
      }
      if (method === 'POST' && url === '/api/auth/logout') {
        return logoutAnswer.promise;
      }
      return undefined;
    });
    await screen.findByRole('navigation', { name: '주 메뉴' });
    const inFlight = client
      .fetchQuery({
        queryKey: ['slow'],
        queryFn: () => api('GET', '/api/admin/batch/failed-dates'),
      })
      .catch(() => null);

    await clickLogout();
    slow.resolve(json(401, UNAUTHORIZED));
    await act(() => inFlight);
    logoutAnswer.resolve(new Response(null, { status: 204 }));
    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    await flushQueryNotifications();

    expect(navigate).not.toHaveBeenCalled();
    expect(visited.filter((location) => location.startsWith('/login'))).toEqual([]);
    expect(screen.getByRole('link', { name: '로그인' })).toBeVisible();
  });

  it('(ID 없음) Given [로그아웃] 응답 전, When me 재조회가 401, Then /login?next=로 이동하지 않고 /jobs에 비로그인 상태다 (6절 라우트 가드)', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    const logoutAnswer = deferred();
    let logoutSent = false;
    const { client, visited } = enter('/my', 'USER', ({ method, url }) => {
      if (method === 'POST' && url === '/api/auth/logout') {
        logoutSent = true;
        return logoutAnswer.promise;
      }
      if (logoutSent && url === '/api/members/me') {
        return Promise.resolve(json(401, UNAUTHORIZED));
      }
      return undefined;
    });

    await clickLogout();
    await waitFor(() => expect(logoutSent).toBe(true));
    await act(() => client.refetchQueries({ queryKey: meQueryKey }));
    logoutAnswer.resolve(new Response(null, { status: 204 }));
    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    await flushQueryNotifications();

    expect(navigate).not.toHaveBeenCalled();
    expect(visited.filter((location) => location.startsWith('/login'))).toEqual([]);
    expect(screen.getByRole('link', { name: '로그인' })).toBeVisible();
  });

  it('(ID 없음) Given [로그아웃]이 끝남, When 그 뒤 새로 보낸 조회가 401, Then /login?next=로 이동한다 (3절 UNAUTHORIZED 행)', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    const logout = loggingOut();
    enter('/my', 'USER', (request) =>
      request.url === '/api/admin/batch/failed-dates'
        ? Promise.resolve(json(401, UNAUTHORIZED))
        : logout(request),
    );

    await clickLogout();
    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    await flushQueryNotifications();
    await act(() => api('GET', '/api/admin/batch/failed-dates').catch(() => null));

    expect(navigate).toHaveBeenCalledWith(expect.stringMatching(/^\/login\?next=/));
  });

  it('(ID 없음) Given [로그아웃]이 500으로 실패함, When 그 뒤 새로 보낸 조회가 401, Then /login?next=로 이동한다 (3절 UNAUTHORIZED 행)', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    enter('/my', 'USER', ({ method, url }) => {
      if (method === 'POST' && url === '/api/auth/logout') {
        return Promise.resolve(json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }));
      }
      return url === '/api/admin/batch/failed-dates'
        ? Promise.resolve(json(401, UNAUTHORIZED))
        : undefined;
    });

    await clickLogout();
    await screen.findByRole('alert');
    await act(() => api('GET', '/api/admin/batch/failed-dates').catch(() => null));

    expect(navigate).toHaveBeenCalledWith(expect.stringMatching(/^\/login\?next=/));
  });

  it('(ID 없음) Given 세션이 이미 끝남, When [로그아웃] 요청 자신이 401, Then /login?next=로 이동한다 (3절 UNAUTHORIZED 행)', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    enter('/my', 'USER', ({ method, url }) =>
      method === 'POST' && url === '/api/auth/logout'
        ? Promise.resolve(json(401, UNAUTHORIZED))
        : undefined,
    );

    await clickLogout();

    await waitFor(() =>
      expect(navigate).toHaveBeenCalledWith(expect.stringMatching(/^\/login\?next=/)),
    );
  });

  it('(ID 없음) Given 로그인 상태로 /my에 있고 /jobs 렌더가 느림, When [로그아웃] 클릭, Then /login?next=를 거치지 않고 /jobs에 도착한다 (5절 성공 동작 로그아웃 행)', async () => {
    const { visited } = renderAt({
      path: '/my',
      session: 'USER',
      routes: slowJobsRoutes,
      handle: loggingOut(),
    });

    await clickLogout();
    await waitFor(() => expect(visited.length).toBeGreaterThan(1));
    await flushQueryNotifications();

    expect(visited.filter((location) => location.startsWith('/login'))).toEqual([]);
    expect(currentLocation()).toBe('/jobs');
  });

  it('(ID 없음) Given 로그아웃 API가 500, When [로그아웃] 클릭, Then 토스트에 5xx 문구가 보이고 로그인 상태로 머문다 (3절 5xx 행)', async () => {
    enter('/my', 'USER', ({ method, url }) =>
      method === 'POST' && url === '/api/auth/logout'
        ? Promise.resolve(json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }))
        : undefined,
    );

    await clickLogout();

    const toasts = within(await screen.findByRole('region', { name: '알림' }));
    expect(await toasts.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')).toBeVisible();
    expect(currentLocation()).toBe('/my');
    expect(screen.getByRole('button', { name: '김농부' })).toBeVisible();
  });
});

describe('상단 바 me 조회 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-02] Given 좁은 화면에서 me를 한 번도 받지 못하고 500, When 렌더, Then 로고만 보이고 [메뉴] 버튼이 없다', async () => {
    stubNarrowScreen();
    enter('/jobs', 'pending', ({ url }) =>
      url === '/api/members/me'
        ? Promise.resolve(json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }))
        : undefined,
    );

    const nav = await screen.findByRole('navigation', { name: '주 메뉴' });

    expect(within(nav).getByRole('link', { name: 'farmlink' })).toBeVisible();
    await waitFor(() => expect(within(nav).queryByRole('button', { name: '메뉴' })).toBeNull());
  });
});
