import { QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { jobDetailOf, jobFileOf } from '../../testing/fixtures';
import { createTestQueryClient, json, stubSession } from '../../testing/session';
import { jobDetailQueryKey, useJobDetail } from './useJobs';
import { useUpdateJob, useUploadNewJobPhotos } from './useJobMutations';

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
    const client = createTestQueryClient();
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

describe('useUploadNewJobPhotos', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-02] Given 사진을 올리기 전에 시작한 첫 상세 조회가 아직 오지 않음, When 업로드가 끝남, Then 상세를 다시 받아 올린 사진이 보인다', async () => {
    let details = 0;
    let releaseOld: () => void = () => {};
    const old = new Promise<Response>((resolve) => {
      releaseOld = () => resolve(json(200, { ...jobDetailOf(), id: 7, files: [] }));
    });
    stubSession('USER', ({ method, url }) => {
      if (method === 'POST' && url === '/api/jobs/7/files') {
        return Promise.resolve(json(201, jobFileOf(900)));
      }
      if (method === 'GET' && url === '/api/jobs/7') {
        details += 1;
        return details === 1
          ? old
          : Promise.resolve(json(200, { ...jobDetailOf(), id: 7, files: [jobFileOf(900)] }));
      }
      return undefined;
    });
    const client = createTestQueryClient();
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    );
    const { result } = renderHook(
      () => ({ detail: useJobDetail(7), upload: useUploadNewJobPhotos() }),
      { wrapper },
    );
    await waitFor(() => expect(details).toBe(1));

    await act(async () => {
      await result.current.upload(7, [new File(['a'], 'a.jpg', { type: 'image/jpeg' })]);
      releaseOld();
    });

    await waitFor(() => expect(result.current.detail.data).toBeDefined());
    expect(result.current.detail.data?.files).toHaveLength(1);
  });
});
