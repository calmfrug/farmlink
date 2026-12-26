import { QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanupPushFake, installPushFake } from '../../testing/pushFake';
import {
  createTestQueryClient,
  type ErrorBody,
  json,
  memberOf,
  requestsOf,
  stubSession,
} from '../../testing/session';
import { setNavigator } from '../client';
import { meQueryKey } from '../queryClient';
import { useEndSession, useLogout } from './useAuthMutations';
import { pushDeviceQueryKey, pushSettingQueryKey } from './usePushSettings';
import { saveOpenForms, trackOpenForm } from '../../lib/draft';

const navigate = vi.hoisted(() => vi.fn());

vi.mock('react-router-dom', async (importOriginal) => ({
  ...(await importOriginal<typeof import('react-router-dom')>()),
  useNavigate: () => navigate,
}));

function wrapperFor(client: ReturnType<typeof createTestQueryClient>) {
  return function Wrapper({ children }: { children: ReactNode }) {
    return <QueryClientProvider client={client}>{children}</QueryClientProvider>;
  };
}

const errorBody = { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] } satisfies ErrorBody;

describe('useEndSession', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    navigate.mockReset();
  });

  it('(ID 없음) Given 로그인 상태, When 세션 끝내기(로그아웃·탈퇴 성공), Then /jobs 이동이 me 비우기보다 먼저다 (5절 성공 동작 로그아웃 행)', async () => {
    stubSession('USER');
    const client = createTestQueryClient();
    client.setQueryData(meQueryKey, memberOf('USER'));
    const close = trackOpenForm('job-new', {
      memberId: 1,
      requestKey: 'k',
      values: { title: '글' },
    });
    saveOpenForms();
    close();
    expect(sessionStorage).toHaveLength(1);
    const events: string[] = [];
    navigate.mockImplementation((to: string) => events.push(`navigate ${to}`));
    client.getQueryCache().subscribe((event) => {
      if (event.type === 'updated' && event.query.queryHash === JSON.stringify(meQueryKey)) {
        events.push(`me ${String(event.query.state.data)}`);
      }
    });
    const { result } = renderHook(() => useEndSession(), {
      wrapper: wrapperFor(client),
    });

    await act(() => result.current());

    expect(events.slice(0, 2)).toEqual(['navigate /jobs', 'me null']);
    expect(sessionStorage).toHaveLength(0);
  });
});

describe('useLogout 푸시 해지', () => {
  afterEach(() => {
    cleanupPushFake();
    navigate.mockReset();
  });

  it('[NOT-03] Given 구독이 있는 USER, When 로그아웃, Then 로그아웃이 성공한 뒤 브라우저 구독만 해지하고 해지가 실패해도 로그아웃을 끝낸다', async () => {
    const fake = installPushFake({ subscribed: true });
    fake.unsubscribeFails = true;
    let unsubscribedAtLogout = -1;
    const fetchMock = stubSession('USER', ({ method, url }) => {
      if (method === 'POST' && url === '/api/auth/logout') {
        unsubscribedAtLogout = fake.calls.unsubscribe;
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      return undefined;
    });
    const client = createTestQueryClient();
    client.setQueryData(meQueryKey, memberOf('USER'));
    const { result } = renderHook(() => useLogout(), { wrapper: wrapperFor(client) });

    act(() => result.current.mutate());

    await waitFor(() => expect(result.current.isSuccess).toBe(true));
    expect(requestsOf(fetchMock)).not.toContain('POST /api/push/subscriptions/unsubscribe');
    expect(unsubscribedAtLogout).toBe(0);
    expect(fake.calls.unsubscribe).toBe(1);
    expect(localStorage.getItem('push.memberId')).toBeNull();
    expect(client.getQueryData(meQueryKey)).toBeNull();
  });

  it('(ID 없음) Given 폼을 쓰던 화면, When 로그아웃 요청이 401, Then 로그인 화면으로 보내되 쓰던 값은 보관하지 않는다', async () => {
    stubSession('USER', ({ method, url }) =>
      method === 'POST' && url === '/api/auth/logout'
        ? Promise.resolve(json(401, { ...errorBody, code: 'UNAUTHORIZED' }))
        : undefined,
    );
    const moved = vi.fn();
    setNavigator(moved);
    const close = trackOpenForm('job-new', {
      memberId: 1,
      requestKey: 'k',
      values: { title: '글' },
    });
    const { result } = renderHook(() => useLogout(), {
      wrapper: wrapperFor(createTestQueryClient()),
    });

    act(() => result.current.mutate());

    await waitFor(() => expect(moved).toHaveBeenCalledWith(expect.stringContaining('expired=1')));
    expect(sessionStorage).toHaveLength(0);
    close();
  });

  it('[MEM-11] Given 비밀번호를 바꿔야 하는 USER의 구독, When 로그아웃, Then 막힌 해지 요청은 보내지 않고 브라우저 구독만 해지한 뒤 로그아웃한다', async () => {
    const fake = installPushFake({ subscribed: true });
    const fetchMock = stubSession('USER', ({ method, url }) =>
      method === 'POST' && url === '/api/auth/logout'
        ? Promise.resolve(new Response(null, { status: 204 }))
        : undefined,
    );
    const client = createTestQueryClient();
    client.setQueryData(meQueryKey, { ...memberOf('USER'), passwordChangeRequired: true });
    const { result } = renderHook(() => useLogout(), { wrapper: wrapperFor(client) });

    act(() => result.current.mutate());

    await waitFor(() => expect(result.current.isSuccess).toBe(true));
    const requests = requestsOf(fetchMock);
    expect(requests).not.toContain('POST /api/push/subscriptions/unsubscribe');
    expect(requests).toContain('POST /api/auth/logout');
    expect(fake.calls.unsubscribe).toBe(1);
  });

  it('[NOT-03] Given 로그아웃 POST가 500, When 로그아웃, Then 이 기기의 구독을 서버와 브라우저 모두 그대로 두고 수신 설정과 기기 상태 쿼리를 무효화한다', async () => {
    const fake = installPushFake({ subscribed: true });
    const fetchMock = stubSession('USER', ({ method, url }) => {
      if (method === 'POST' && url === '/api/push/subscriptions/unsubscribe') {
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      if (method === 'POST' && url === '/api/auth/logout') {
        return Promise.resolve(json(500, errorBody));
      }
      return undefined;
    });
    const client = createTestQueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const { result } = renderHook(() => useLogout(), { wrapper: wrapperFor(client) });

    act(() => result.current.mutate());

    await waitFor(() => expect(result.current.isError).toBe(true));
    expect(requestsOf(fetchMock)).not.toContain('POST /api/push/subscriptions/unsubscribe');
    expect(fake.calls.unsubscribe).toBe(0);
    expect(fake.subscription).not.toBeNull();
    expect(invalidate).toHaveBeenCalledWith({ queryKey: pushSettingQueryKey });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: pushDeviceQueryKey });
  });

  it('[NOT-03] Given 푸시 미지원 환경, When 로그아웃, Then 해지 요청을 보내지 않는다', async () => {
    const fetchMock = stubSession('USER', ({ method, url }) =>
      method === 'POST' && url === '/api/auth/logout'
        ? Promise.resolve(new Response(null, { status: 204 }))
        : undefined,
    );
    const client = createTestQueryClient();
    const { result } = renderHook(() => useLogout(), { wrapper: wrapperFor(client) });

    act(() => result.current.mutate());

    await waitFor(() => expect(result.current.isSuccess).toBe(true));
    expect(requestsOf(fetchMock)).not.toContain('POST /api/push/subscriptions/unsubscribe');
  });

  it('[NOT-03] Given 이 기기에 구독이 없음, When 로그아웃, Then 해지 요청을 보내지 않는다', async () => {
    installPushFake({ subscribed: false });
    const fetchMock = stubSession('USER', ({ method, url }) =>
      method === 'POST' && url === '/api/auth/logout'
        ? Promise.resolve(new Response(null, { status: 204 }))
        : undefined,
    );
    const client = createTestQueryClient();
    const { result } = renderHook(() => useLogout(), { wrapper: wrapperFor(client) });

    act(() => result.current.mutate());

    await waitFor(() => expect(result.current.isSuccess).toBe(true));
    expect(requestsOf(fetchMock)).not.toContain('POST /api/push/subscriptions/unsubscribe');
  });
});
