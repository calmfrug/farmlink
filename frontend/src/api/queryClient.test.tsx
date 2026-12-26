import { QueryClient, QueryClientProvider, useMutation, useQuery } from '@tanstack/react-query';
import { act, renderHook } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, type ErrorCode } from './client';
import { createQueryClient } from './queryClient';

function failure(status: number, code: ErrorCode | null) {
  return new ApiError({ status, code, message: '', fieldErrors: [] });
}

function wrapperFor(client: QueryClient) {
  return ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  );
}

async function runQuery(queryFn: () => Promise<never>) {
  const client = createQueryClient();
  renderHook(() => useQuery({ queryKey: ['x'], queryFn }), { wrapper: wrapperFor(client) });
  await act(() => vi.advanceTimersByTimeAsync(60_000));
}

async function settle<T>(promise: Promise<T>) {
  const result = promise.then(
    () => undefined,
    () => undefined,
  );
  await vi.advanceTimersByTimeAsync(60_000);
  await result;
}

describe('queryClient', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it.each<[string, ApiError]>([
    ['503', failure(503, 'SERVICE_UNAVAILABLE')],
    ['500', failure(500, 'INTERNAL_ERROR')],
    ['네트워크 오류', failure(0, null)],
  ])('(ID 없음) Given 조회가 %s, When 쿼리 실행, Then 1회 재시도한다', async (_name, error) => {
    const queryFn = vi.fn(() => Promise.reject(error));

    await runQuery(queryFn);

    expect(queryFn).toHaveBeenCalledTimes(2);
  });

  it.each<[number, ErrorCode]>([
    [400, 'INVALID_INPUT'],
    [403, 'FORBIDDEN'],
    [404, 'NOT_FOUND'],
    [409, 'INVALID_STATE'],
  ])(
    '(ID 없음) Given 조회가 %i %s, When 쿼리 실행, Then 재시도하지 않는다',
    async (status, code) => {
      const queryFn = vi.fn(() => Promise.reject(failure(status, code)));

      await runQuery(queryFn);

      expect(queryFn).toHaveBeenCalledTimes(1);
    },
  );

  it('(ID 없음) Given 조회 기본값, When 쿼리 옵션을 읽으면, Then staleTime은 0이다', () => {
    expect(createQueryClient().getDefaultOptions().queries?.staleTime).toBe(0);
  });

  it.each<[string, ApiError]>([
    ['503', failure(503, 'SERVICE_UNAVAILABLE')],
    ['네트워크 오류', failure(0, null)],
    ['409', failure(409, 'INVALID_STATE')],
  ])('(ID 없음) Given 변경이 %s, When 실행, Then 재시도하지 않는다', async (_name, error) => {
    const mutationFn = vi.fn(() => Promise.reject(error));
    const { result } = renderHook(() => useMutation({ mutationFn }), {
      wrapper: wrapperFor(createQueryClient()),
    });

    await act(() => settle(result.current.mutateAsync()));

    expect(mutationFn).toHaveBeenCalledTimes(1);
  });

  it.each<[string, () => Promise<unknown>]>([
    ['성공', () => Promise.resolve('저장')],
    ['실패', () => Promise.reject(failure(409, 'INVALID_STATE'))],
  ])(
    '(ID 없음) Given 받아 둔 검색 목록, When 변경이 %s, Then 검색 목록만 낡은 것으로 표시된다',
    async (_name, mutationFn) => {
      const client = createQueryClient();
      const searches = [
        ['jobs', 'search', {}],
        ['seekerPosts', 'search', {}],
      ];
      const other = ['codes', 'REGION'];
      [...searches, other].forEach((key) => client.setQueryData(key, []));
      const { result } = renderHook(() => useMutation({ mutationFn }), {
        wrapper: wrapperFor(client),
      });

      await act(() => settle(result.current.mutateAsync()));

      searches.forEach((key) => expect(client.getQueryState(key)?.isInvalidated).toBe(true));
      expect(client.getQueryState(other)?.isInvalidated).toBe(false);
    },
  );
});
