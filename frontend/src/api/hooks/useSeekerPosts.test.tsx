import { QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ToastProvider } from '../../components/Toast';
import { json, stubSession } from '../../testing/session';
import { createQueryClient } from '../queryClient';
import { useSendOffer, useUpdateSeekerPost } from './useSeekerPosts';

describe('useSendOffer', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-03] Given 제안이 409 HEADCOUNT_FULL, When 보냄, Then 상세와 모달의 내 공고 목록 키를 무효화한다', async () => {
    stubSession('USER', ({ method, url }) =>
      method === 'POST' && url === '/api/seeker-posts/7/offers'
        ? Promise.resolve(
            json(409, { code: 'HEADCOUNT_FULL', message: '가득 찼어요.', fieldErrors: [] }),
          )
        : undefined,
    );
    const client = createQueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>
        <ToastProvider>{children}</ToastProvider>
      </QueryClientProvider>
    );
    const { result } = renderHook(() => useSendOffer(7), { wrapper });

    act(() => result.current.mutate({ jobPostId: 101, workDates: ['2031-03-01'] }));

    await waitFor(() => expect(result.current.isError).toBe(true));
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['seekerPosts', 'detail', 7] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['jobs', 'mine'] });
  });

  it('[SEK-03] Given 제안 요청이 네트워크 오류로 끝남, When 보냄, Then 결과를 알 수 없으므로 같은 키를 무효화한다', async () => {
    stubSession('USER', ({ method, url }) =>
      method === 'POST' && url === '/api/seeker-posts/7/offers'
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
    const { result } = renderHook(() => useSendOffer(7), { wrapper });

    act(() => result.current.mutate({ jobPostId: 101, workDates: ['2031-03-01'] }));

    await waitFor(() => expect(result.current.isError).toBe(true));
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['seekerPosts', 'detail', 7] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['jobs', 'mine'] });
  });

  it('[SEK-03] Given 수정 요청이 네트워크 오류로 끝남, When 보냄, Then 상세와 내 글 키를 무효화한다', async () => {
    stubSession('USER', ({ method, url }) =>
      method === 'PATCH' && url === '/api/seeker-posts/7'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : undefined,
    );
    const client = createQueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    );
    const { result } = renderHook(() => useUpdateSeekerPost(7), { wrapper });

    act(() => result.current.mutate({}));

    await waitFor(() => expect(result.current.isError).toBe(true));
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['seekerPosts', 'detail', 7] });
  });
});
