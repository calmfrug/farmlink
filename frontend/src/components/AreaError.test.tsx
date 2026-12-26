import { QueryClientProvider, useQuery } from '@tanstack/react-query';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { ApiError } from '../api/client';
import { AreaError } from './AreaError';
import { createTestQueryClient } from '../testing/session';

function JobList({ queryFn }: { queryFn: () => Promise<string[]> }) {
  const query = useQuery({ queryKey: ['jobs', 'search', {}], queryFn });
  if (query.isError) {
    return <AreaError error={query.error} onRetry={() => void query.refetch()} />;
  }
  return <p>{query.isPending ? '불러오는 중' : query.data.join(',')}</p>;
}

describe('AreaError', () => {
  it('(ID 없음) Given 조회 실패 영역, When [다시 시도] 클릭, Then 같은 쿼리를 다시 부른다', async () => {
    const user = userEvent.setup();
    const queryFn = vi
      .fn<() => Promise<string[]>>()
      .mockRejectedValueOnce(
        new ApiError({ status: 400, code: 'INVALID_INPUT', message: '', fieldErrors: [] }),
      )
      .mockResolvedValueOnce(['사과 수확']);
    render(
      <QueryClientProvider client={createTestQueryClient()}>
        <JobList queryFn={queryFn} />
      </QueryClientProvider>,
    );

    await user.click(await screen.findByRole('button', { name: '다시 시도' }));

    expect(await screen.findByText('사과 수확')).toBeVisible();
    expect(queryFn).toHaveBeenCalledTimes(2);
  });

  it('(ID 없음) Given 5xx 조회 실패, When 영역 오류 렌더, Then 3절 5xx 문구를 보인다', () => {
    render(
      <AreaError
        error={new ApiError({ status: 500, code: 'INTERNAL_ERROR', message: 'x', fieldErrors: [] })}
        onRetry={() => {}}
      />,
    );

    expect(screen.getByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')).toBeVisible();
  });

  it('(ID 없음) Given form 안의 영역 오류, When [다시 시도] 클릭, Then onRetry만 불리고 form은 제출되지 않는다', async () => {
    const user = userEvent.setup();
    const onRetry = vi.fn();
    const onSubmit = vi.fn((event: React.FormEvent) => event.preventDefault());
    render(
      <form onSubmit={onSubmit}>
        <AreaError
          error={
            new ApiError({ status: 500, code: 'INTERNAL_ERROR', message: 'x', fieldErrors: [] })
          }
          onRetry={onRetry}
        />
      </form>,
    );

    await user.click(screen.getByRole('button', { name: '다시 시도' }));

    expect(onRetry).toHaveBeenCalledTimes(1);
    expect(onSubmit).not.toHaveBeenCalled();
  });
});
