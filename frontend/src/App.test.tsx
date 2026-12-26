import { act, render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { setNavigator } from './api/client';
import { meQueryKey, queryClient } from './api/queryClient';
import App from './App';
import { json, stubSession, urlOf } from './testing/session';

describe('App', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    queryClient.clear();
    window.history.pushState({}, '', '/');
  });

  it('(ID 없음) Given 앱 시작 때 GET /api/members/me가 401, When 앱 렌더, Then 이동하지 않고 비로그인 상태다', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    const fetchMock = stubSession('guest');

    render(<App />);

    const nav = await screen.findByRole('navigation', { name: '주 메뉴' });
    expect(await within(nav).findByRole('link', { name: '로그인' })).toBeVisible();
    expect(navigate).not.toHaveBeenCalled();
    const sessionRequests = fetchMock.mock.calls
      .map(([input]) => urlOf(input))
      .filter((url) => url.startsWith('/api/auth/') || url.startsWith('/api/members/'));
    expect(sessionRequests).toEqual(['/api/auth/csrf', '/api/members/me']);
  });

  it('(ID 없음) Given CSRF 응답이 오지 않음, When 앱 렌더, Then 기다리지 않고 me를 받아 이름을 보인다', async () => {
    stubSession('USER', ({ url }) =>
      url.startsWith('/api/auth/csrf') ? new Promise<Response>(() => {}) : undefined,
    );

    render(<App />);

    expect(await screen.findByRole('button', { name: '김농부' })).toBeVisible();
  });

  it('(ID 없음) Given 로그인한 USER가 /my에 있음, When me 재조회가 401, Then 캐시가 비고 /login?next=%2Fmy로 이동한다', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    window.history.pushState({}, '', '/my');
    const fetchMock = stubSession('USER');
    render(<App />);
    await screen.findByRole('button', { name: '김농부' });
    queryClient.setQueryData(['jobs', 'mine', {}], { content: [] });
    fetchMock.mockImplementation(() =>
      Promise.resolve(json(401, { code: 'UNAUTHORIZED', message: '', fieldErrors: [] })),
    );

    await act(() => queryClient.invalidateQueries({ queryKey: meQueryKey }));

    expect(navigate).toHaveBeenCalledWith('/login?next=%2Fmy&expired=1');
    expect(queryClient.getQueryData(['jobs', 'mine', {}])).toBeUndefined();
  });
});
