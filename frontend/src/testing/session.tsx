import { QueryClientProvider } from '@tanstack/react-query';
import { act, cleanup, render, screen } from '@testing-library/react';
import { useEffect, type ReactNode } from 'react';
import { RouterProvider, createMemoryRouter, useLocation, useNavigate } from 'react-router-dom';
import { beforeAll, expect, vi } from 'vitest';
import { setNavigator } from '../api/client';
import { createQueryClient, meQueryKey } from '../api/queryClient';
import type { components } from '../api/schema';
import { AuthProvider } from '../auth/AuthContext';
import { ToastProvider } from '../components/Toast';
import { AstryxLocale } from '../routes/AstryxProviders';

type MemberMe = components['schemas']['MemberMe'];

beforeAll(async () => {
  await Promise.allSettled([
    import('../pages/admin'),
    import('../pages/auth'),
    import('../pages/jobs'),
    import('../pages/members'),
    import('../pages/my'),
    import('../pages/review'),
    import('../pages/seekers'),
  ]);
});

export type Session = 'pending' | 'guest' | 'USER' | 'ADMIN';

export function memberOf(memberType: 'USER' | 'ADMIN'): MemberMe {
  return {
    id: 1,
    name: memberType === 'ADMIN' ? '관리자' : '김농부',
    memberType,
    status: 'ACTIVE',
    email: memberType === 'ADMIN' ? 'admin@farm.com' : 'farmer@farm.com',
    createdAt: '2026-12-01T09:00:00+09:00',
    passwordChangeRequired: false,
    otpSetupRequired: false,
  };
}

export function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

function meResponse(session: Session): Promise<Response> {
  switch (session) {
    case 'pending':
      return new Promise<Response>(() => {});
    case 'guest':
      return Promise.resolve(json(401, { code: 'UNAUTHORIZED', message: '', fieldErrors: [] }));
    case 'USER':
    case 'ADMIN':
      return Promise.resolve(json(200, memberOf(session)));
  }
}

export function urlOf(input: RequestInfo | URL): string {
  if (typeof input === 'string') {
    return input;
  }
  return input instanceof URL ? input.href : input.url;
}

export type ApiHandler = (request: {
  method: string;
  url: string;
  body: unknown;
}) => Promise<Response> | undefined;

function bodyOf(init: RequestInit | undefined): unknown {
  return typeof init?.body === 'string' ? JSON.parse(init.body) : undefined;
}

export function requestsOf(fetchMock: ReturnType<typeof stubSession>): string[] {
  return fetchMock.mock.calls.map(
    ([input, init]) => `${(init?.method ?? 'GET').toUpperCase()} ${urlOf(input)}`,
  );
}

export function stubSession(session: Session, handle?: ApiHandler) {
  const fetchMock = vi.fn<typeof fetch>((input, init) => {
    const url = urlOf(input);
    const method = (init?.method ?? 'GET').toUpperCase();
    const handled = handle?.({ method, url, body: bodyOf(init) });
    if (handled !== undefined) {
      return handled;
    }
    if (url === '/api/auth/csrf') {
      return Promise.resolve(json(200, { headerName: 'X-XSRF-TOKEN', token: 'csrf-token' }));
    }
    if (url === '/api/members/me') {
      return meResponse(session);
    }
    return Promise.reject(new Error(`예상하지 못한 요청: ${url}`));
  });
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

export function GoBackButton({ to }: { to: string }) {
  const navigate = useNavigate();
  return (
    <button type="button" onClick={() => void navigate(to)}>
      주소 이동
    </button>
  );
}

function LocationProbe({ visited }: { visited: string[] }) {
  const location = useLocation();
  const current = location.pathname + location.search;
  useEffect(() => {
    visited.push(current);
  }, [visited, current]);
  return (
    <output data-testid="location" hidden>
      {current}
    </output>
  );
}

export function queryAnyDialog(): HTMLElement | null {
  return screen.queryByRole('dialog') ?? screen.queryByRole('alertdialog');
}

export function currentLocation(): string | null {
  return screen.getByTestId('location').textContent;
}

export function renderAt({
  path,
  session,
  routes,
  handle,
}: {
  path: string;
  session: Session;
  routes: ReactNode;
  handle?: ApiHandler;
}) {
  const fetchMock = stubSession(session, handle);
  const client = createQueryClient();
  const visited: string[] = [];
  const router = createMemoryRouter(
    [
      {
        path: '*',
        element: (
          <>
            {routes}
            <LocationProbe visited={visited} />
          </>
        ),
      },
    ],
    { initialEntries: [path] },
  );
  render(
    <QueryClientProvider client={client}>
      <AuthProvider>
        <AstryxLocale>
          <ToastProvider>
            <RouterProvider router={router} useTransitions={false} />
          </ToastProvider>
        </AstryxLocale>
      </AuthProvider>
    </QueryClientProvider>,
  );
  return { client, fetchMock, router, visited };
}

export async function expireSession({
  client,
  fetchMock,
}: Pick<ReturnType<typeof renderAt>, 'client' | 'fetchMock'>): Promise<void> {
  const navigate = vi.fn();
  setNavigator(navigate);
  fetchMock.mockImplementation(() =>
    Promise.resolve(json(401, { code: 'UNAUTHORIZED', message: '', fieldErrors: [] })),
  );
  await act(() => client.invalidateQueries({ queryKey: meQueryKey }));
  expect(navigate).toHaveBeenCalled();
  cleanup();
}

export function flushQueryNotifications(): Promise<void> {
  return act(() => new Promise<void>((resolve) => setTimeout(resolve, 0)));
}
