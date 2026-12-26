import { QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { createTestQueryClient, stubSession } from '../../testing/session';
import { meQueryKey } from '../queryClient';
import { useUpdateMe } from './useMe';

describe('useUpdateMe', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-04] Given 내 정보 수정이 네트워크 오류로 끝남, When 보냄, Then 결과를 알 수 없으므로 내 정보 키를 무효화한다', async () => {
    stubSession('USER', ({ method, url }) =>
      method === 'PATCH' && url === '/api/members/me'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : undefined,
    );
    const client = createTestQueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    );
    const { result } = renderHook(() => useUpdateMe(), { wrapper });

    act(() => result.current.mutate({}));

    await waitFor(() => expect(result.current.isError).toBe(true));
    expect(invalidate).toHaveBeenCalledWith({ queryKey: meQueryKey });
  });
});
