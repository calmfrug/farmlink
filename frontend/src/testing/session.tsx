import { QueryClientProvider } from '@tanstack/react-query';
import { act, render, screen } from '@testing-library/react';
import type { ReactNode } from 'react';
import { MemoryRouter, useLocation } from 'react-router-dom';
import { vi } from 'vitest';
import { createQueryClient } from '../api/queryClient';
import type { components } from '../api/schema';
import { AuthProvider } from '../auth/AuthContext';

type MemberMe = components['schemas']['MemberMe'];

export type Session = 'pending' | 'guest' | 'USER' | 'ADMIN';

export function memberOf(memberType: 'USER' | 'ADMIN'): MemberMe {
  return {
    id: 1,
    name: memberType === 'ADMIN' ? '관리자' : '김농부',
    memberType,
    status: 'ACTIVE',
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

export function stubSession(session: Session) {
  const fetchMock = vi.fn<typeof fetch>((input) => {
    const url = urlOf(input);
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

function LocationProbe() {
  const location = useLocation();
  return (
    <output data-testid="location" hidden>
      {location.pathname + location.search}
    </output>
  );
}

export function currentLocation(): string | null {
  return screen.getByTestId('location').textContent;
}

export function renderAt({
  path,
  session,
  routes,
}: {
  path: string;
  session: Session;
  routes: ReactNode;
}) {
  const fetchMock = stubSession(session);
  const client = createQueryClient();
  render(
    <QueryClientProvider client={client}>
      <AuthProvider>
        <MemoryRouter initialEntries={[path]}>
          {routes}
          <LocationProbe />
        </MemoryRouter>
      </AuthProvider>
    </QueryClientProvider>,
  );
  return { client, fetchMock };
}

export function flushQueryNotifications(): Promise<void> {
  return act(() => new Promise<void>((resolve) => setTimeout(resolve, 0)));
}
