import { QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { createQueryClient, meQueryKey } from '../queryClient';
import { memberOf, stubSession } from '../../testing/session';
import { useEndSession } from './useAuthMutations';

const navigate = vi.hoisted(() => vi.fn());

vi.mock('react-router-dom', async (importOriginal) => ({
  ...(await importOriginal<typeof import('react-router-dom')>()),
  useNavigate: () => navigate,
}));

describe('useEndSession', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    navigate.mockReset();
  });

  it('(ID 없음) Given 로그인 상태, When 세션 끝내기(로그아웃·탈퇴 성공), Then /jobs 이동이 me 비우기보다 먼저다 (5절 성공 동작 로그아웃 행)', async () => {
    stubSession('USER');
    const client = createQueryClient();
    client.setQueryData(meQueryKey, memberOf('USER'));
    const events: string[] = [];
    navigate.mockImplementation((to: string) => events.push(`navigate ${to}`));
    client.getQueryCache().subscribe((event) => {
      if (event.type === 'updated' && event.query.queryHash === JSON.stringify(meQueryKey)) {
        events.push(`me ${String(event.query.state.data)}`);
      }
    });
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    );
    const { result } = renderHook(() => useEndSession(), { wrapper });

    await act(() => result.current());

    expect(events.slice(0, 2)).toEqual(['navigate /jobs', 'me null']);
  });
});
