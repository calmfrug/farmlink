import { QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ToastProvider } from '../../components/Toast';
import { stubSession } from '../../testing/session';
import { createQueryClient } from '../queryClient';
import { useApply } from './useApplications';

describe('useApply', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-01] Given 지원 요청이 네트워크 오류로 끝남, When 지원함, Then 결과를 알 수 없으므로 공고 상세와 내 지원 키를 무효화한다', async () => {
    stubSession('USER', ({ method, url }) =>
      method === 'POST' && url === '/api/jobs/5/applications'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : undefined,
    );
    const client = createQueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>
        <ToastProvider>{children}</ToastProvider>
      </QueryClientProvider>
    );
    const { result } = renderHook(() => useApply(5), { wrapper });

    act(() => result.current.mutate(['2031-03-01']));

    await waitFor(() => expect(result.current.isError).toBe(true));
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['applications', 'mine'] });
  });
});
