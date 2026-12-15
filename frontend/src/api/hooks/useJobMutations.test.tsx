import { QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { stubSession } from '../../testing/session';
import { createQueryClient } from '../queryClient';
import { jobDetailQueryKey } from './useJobs';
import { useUpdateJob } from './useJobMutations';

describe('useUpdateJob', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-03] Given 수정 요청이 네트워크 오류로 끝남, When 보냄, Then 결과를 알 수 없으므로 상세, 내 공고, 검색 키를 무효화한다', async () => {
    stubSession('USER', ({ method, url }) =>
      method === 'PATCH' && url === '/api/jobs/7'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : undefined,
    );
    const client = createQueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    );
    const { result } = renderHook(() => useUpdateJob(7), { wrapper });

    act(() => result.current.mutate({}));

    await waitFor(() => expect(result.current.isError).toBe(true));
    expect(invalidate).toHaveBeenCalledWith({ queryKey: jobDetailQueryKey(7) });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['jobs', 'mine'] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['jobs', 'search'] });
  });
});
