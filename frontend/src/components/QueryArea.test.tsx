import {
  QueryClient,
  QueryClientProvider,
  useInfiniteQuery,
  useQuery,
} from '@tanstack/react-query';
import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ReactNode } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { ApiError, type ErrorCode } from '../api/client';
import { refetchNotices } from '../testing/refetch';
import { QueryArea } from './QueryArea';

function failure(status: number, code: ErrorCode) {
  return new ApiError({ status, code, message: '', fieldErrors: [] });
}

function Area({ load }: { load: () => Promise<string> }) {
  const query = useQuery({ queryKey: ['thing'], queryFn: load });
  return (
    <QueryArea query={query} notFound={<p>없는 글</p>} forbidden={<p>권한 없음</p>}>
      {(data) => <p>{data}</p>}
    </QueryArea>
  );
}

function NextPages({ load }: { load: (page: number) => Promise<string> }) {
  const query = useInfiniteQuery({
    queryKey: ['pages'],
    queryFn: ({ pageParam }) => load(pageParam),
    initialPageParam: 0,
    getNextPageParam: (_last, pages) => pages.length,
  });
  return (
    <QueryArea query={query}>
      {(data) => (
        <button type="button" onClick={() => void query.fetchNextPage()}>
          {data.pages.join(', ')}
        </button>
      )}
    </QueryArea>
  );
}

function setup(children: ReactNode) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(<QueryClientProvider client={client}>{children}</QueryClientProvider>);
  return client;
}

describe('QueryArea', () => {
  it('(ID 없음) Given 받은 내용이 없음, When 조회가 503, Then 안내 대신 영역 오류와 [다시 시도]가 보인다', async () => {
    setup(<Area load={() => Promise.reject(failure(503, 'SERVICE_UNAVAILABLE'))} />);

    expect(await screen.findByRole('button', { name: '다시 시도' })).toBeVisible();
    expect(refetchNotices()).toHaveLength(0);
  });

  it('(ID 없음) Given 다시 받기 실패 안내, When [다시 시도]가 성공, Then 새 내용이 보이고 안내가 사라진다', async () => {
    const load = vi
      .fn<() => Promise<string>>()
      .mockResolvedValueOnce('전에 받은 글')
      .mockRejectedValueOnce(failure(503, 'SERVICE_UNAVAILABLE'))
      .mockResolvedValueOnce('새로 받은 글');
    const client = setup(<Area load={load} />);
    await screen.findByText('전에 받은 글');
    await act(() => client.invalidateQueries());
    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByText('전에 받은 글')).toBeVisible();

    await userEvent.setup().click(screen.getByRole('button', { name: '다시 시도' }));

    expect(await screen.findByText('새로 받은 글')).toBeVisible();
    expect(refetchNotices()).toHaveLength(0);
  });

  it.each<[number, ErrorCode, string]>([
    [404, 'NOT_FOUND', '없는 글'],
    [403, 'FORBIDDEN', '권한 없음'],
  ])(
    '(ID 없음) Given 받은 내용, When 다시 받기가 %i %s, Then 전에 받은 내용을 치우고 "%s"이 보인다',
    async (status, code, message) => {
      const load = vi
        .fn<() => Promise<string>>()
        .mockResolvedValueOnce('전에 받은 글')
        .mockRejectedValue(failure(status, code));
      const client = setup(<Area load={load} />);
      await screen.findByText('전에 받은 글');

      await act(() => client.invalidateQueries());

      expect(await screen.findByText(message)).toBeVisible();
      expect(screen.queryByText('전에 받은 글')).not.toBeInTheDocument();
    },
  );

  it('(ID 없음) Given 첫 쪽을 받음, When 다음 쪽이 503, Then 첫 쪽이 남고 다시 받기 안내는 없다', async () => {
    const load = vi.fn((page: number) =>
      page === 0 ? Promise.resolve('첫 쪽') : Promise.reject(failure(503, 'SERVICE_UNAVAILABLE')),
    );
    setup(<NextPages load={load} />);

    await userEvent.setup().click(await screen.findByRole('button', { name: '첫 쪽' }));

    await waitFor(() => expect(load).toHaveBeenCalledTimes(2));
    await act(() => new Promise((resolve) => setTimeout(resolve, 0)));
    expect(screen.getByRole('button', { name: '첫 쪽' })).toBeVisible();
    expect(refetchNotices()).toHaveLength(0);
  });
});
