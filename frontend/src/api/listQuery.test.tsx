import { QueryClient, QueryClientProvider, focusManager } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useCursorQuery } from './cursorQuery';
import { useListQuery } from './listQuery';

function setup() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  );
  return wrapper;
}

type Props = { entity: number; page: string };

function render() {
  return renderHook(
    ({ entity, page }: Props) =>
      useListQuery({
        queryKey: ['things', entity, { page }],
        queryFn: () =>
          new Promise<string>((resolve) => setTimeout(() => resolve(`${entity}-${page}`), 20)),
      }),
    { wrapper: setup(), initialProps: { entity: 1, page: '0' } },
  );
}

describe('useListQuery', () => {
  it('(ID 없음) Given 첫 조회, When 받는 중, Then 데이터가 없고 isPlaceholderData가 아니다', () => {
    const { result } = render();

    expect(result.current.data).toBeUndefined();
    expect(result.current.isPlaceholderData).toBe(false);
  });

  it('(ID 없음) Given 같은 목록, When 쪽이 바뀜, Then 새 결과가 올 때까지 이전 행을 유지한다', async () => {
    const { result, rerender } = render();
    await waitFor(() => expect(result.current.data).toBe('1-0'));

    rerender({ entity: 1, page: '1' });

    expect(result.current.data).toBe('1-0');
    expect(result.current.isPlaceholderData).toBe(true);
    await waitFor(() => expect(result.current.data).toBe('1-1'));
    expect(result.current.isPlaceholderData).toBe(false);
  });

  it('(ID 없음) Given 다른 대상의 목록, When 대상이 바뀜, Then 이전 대상의 행을 보이지 않는다', async () => {
    const { result, rerender } = render();
    await waitFor(() => expect(result.current.data).toBe('1-0'));

    rerender({ entity: 2, page: '0' });

    expect(result.current.data).toBeUndefined();
    expect(result.current.isPlaceholderData).toBe(false);
    await waitFor(() => expect(result.current.data).toBe('2-0'));
  });
});

type RowsProps = { fetchRows: () => Promise<string> };

function useRowList({ fetchRows }: RowsProps) {
  return useListQuery({ queryKey: ['things', {}], queryFn: fetchRows });
}

function useRowPages({ fetchRows }: RowsProps) {
  return useCursorQuery({
    queryKey: ['things', {}],
    fetchPage: async () => ({ rows: await fetchRows(), nextCursor: null }),
    enabled: true,
  });
}

function returnToTab() {
  act(() => {
    focusManager.setFocused(false);
    focusManager.setFocused(true);
  });
}

describe.each([
  ['목록', useRowList],
  ['이어 보는 목록', useRowPages],
])('탭으로 돌아왔을 때 %s', (_name, useRows) => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-12T03:00:00Z') });
  });

  afterEach(() => {
    vi.useRealTimers();
    focusManager.setFocused(undefined);
  });

  it.each([
    ['1분이 되기 전', 59_999, 1],
    ['1분이 지난 뒤', 60_000, 2],
  ])(
    '(ID 없음) Given 받은 행, When %s(%i ms) 돌아옴, Then 요청은 모두 %i번이다',
    async (_when, elapsed, requests) => {
      const fetchRows = vi.fn(() => Promise.resolve('행'));
      const { result } = renderHook(() => useRows({ fetchRows }), {
        wrapper: setup(),
      });
      await waitFor(() => expect(result.current.isSuccess).toBe(true));

      vi.setSystemTime(Date.now() + elapsed);
      returnToTab();
      await waitFor(() => expect(result.current.isFetching).toBe(false));

      expect(fetchRows).toHaveBeenCalledTimes(requests);
    },
  );

  it('(ID 없음) Given 받기에 실패한 목록, When 바로 돌아옴, Then 1분을 기다리지 않고 다시 받는다', async () => {
    const fetchRows = vi
      .fn<() => Promise<string>>()
      .mockRejectedValueOnce(new Error('실패'))
      .mockResolvedValue('행');
    const { result } = renderHook(() => useRows({ fetchRows }), { wrapper: setup() });
    await waitFor(() => expect(result.current.isError).toBe(true));

    returnToTab();

    await waitFor(() => expect(result.current.isSuccess).toBe(true));
    expect(fetchRows).toHaveBeenCalledTimes(2);
  });
});

describe('이어 보는 목록에 다시 들어올 때', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-12T03:00:00Z') });
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it.each([
    ['1분이 되기 전', 59_999, 1],
    ['1분이 지난 뒤', 60_000, 2],
  ])(
    '(ID 없음) Given 받은 행, When %s(%i ms) 화면에 다시 들어옴, Then 요청은 모두 %i번이다',
    async (_when, elapsed, requests) => {
      const fetchRows = vi.fn(() => Promise.resolve('행'));
      const wrapper = setup();
      const first = renderHook(() => useRowPages({ fetchRows }), { wrapper });
      await waitFor(() => expect(first.result.current.isSuccess).toBe(true));
      first.unmount();

      vi.setSystemTime(Date.now() + elapsed);
      const second = renderHook(() => useRowPages({ fetchRows }), { wrapper });
      await waitFor(() => expect(second.result.current.isFetching).toBe(false));

      expect(second.result.current.isSuccess).toBe(true);
      expect(fetchRows).toHaveBeenCalledTimes(requests);
    },
  );

  it('(ID 없음) Given 받는 중인 목록, When 화면을 떠남, Then 취소 신호가 온다', async () => {
    let signal: AbortSignal | undefined;
    const { unmount } = renderHook(
      () =>
        useCursorQuery({
          queryKey: ['things', {}],
          fetchPage: (_cursor, given) => {
            signal = given;
            return new Promise<{ nextCursor: null }>(() => {});
          },
          enabled: true,
        }),
      { wrapper: setup() },
    );
    await waitFor(() => expect(signal).toBeDefined());

    unmount();

    expect(signal?.aborted).toBe(true);
  });
});
