import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { describe, expect, it } from 'vitest';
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
