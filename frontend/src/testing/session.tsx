import { QueryClientProvider, type QueryClient } from '@tanstack/react-query';
import { act, cleanup, render, screen } from '@testing-library/react';
import { useEffect, type ReactNode } from 'react';
import { RouterProvider, createMemoryRouter, useLocation, useNavigate } from 'react-router-dom';
import { beforeAll, expect, vi } from 'vitest';
import { setNavigator } from '../api/client';
import { createQueryClient, meQueryKey } from '../api/queryClient';
import type { ErrorCode, FieldError } from '../api/apiError';
import type { AnyResult, Method, UrlOf } from '../api/paths';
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

export type ErrorBody = { code: ErrorCode; message: string; fieldErrors: readonly FieldError[] };

type ReadonlyList<T> = T extends readonly (infer Item)[] ? readonly Item[] : T;

export type ResponseBody = ReadonlyList<Exclude<AnyResult, string | null>> | ErrorBody;

export function json(status: number, body: ResponseBody): Response {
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

type SecurityFilterUrl<M extends Method> = M extends 'POST' ? '/api/auth/logout' : never;

type RequestOf<M extends Method> = {
  method: M;
  url: UrlOf<M> | `${UrlOf<M>}?${string}` | SecurityFilterUrl<M>;
  body: unknown;
};

export type ApiRequest = { [M in Method]: RequestOf<M> }[Method];

const METHODS = new Set(['GET', 'POST', 'PUT', 'PATCH', 'DELETE']);

function isApiRequest(request: {
  method: string;
  url: string;
  body: unknown;
}): request is ApiRequest {
  return METHODS.has(request.method) && request.url.startsWith('/api/');
}

export type ApiHandler = (request: ApiRequest) => Promise<Response> | undefined;

export function hasQuery(url: string, path: UrlOf<'GET'>): boolean {
  return url.startsWith(`${path}?`);
}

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
    const request = { method, url, body: bodyOf(init) };
    const handled = isApiRequest(request) ? handle?.(request) : undefined;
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

export function createTestQueryClient(): QueryClient {
  const client = createQueryClient();
  const defaults = client.getDefaultOptions();
  client.setDefaultOptions({ ...defaults, queries: { ...defaults.queries, retryDelay: 0 } });
  return client;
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
  const client = createTestQueryClient();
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
