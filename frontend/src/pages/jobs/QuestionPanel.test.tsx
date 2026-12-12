import { QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { createQueryClient } from '../../api/queryClient';
import { json } from '../../testing/session';
import { QuestionPage } from './QuestionPanel';

const jobKeyOf = (id: number) => ['jobs', id];

describe('QuestionPage', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-06] Given 문의 목록이 404, When 부모가 다시 렌더, Then 공고 쿼리 무효화는 한 번뿐이다', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn<typeof fetch>(() =>
        Promise.resolve(json(404, { code: 'NOT_FOUND', message: '', fieldErrors: [] })),
      ),
    );
    const client = createQueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    function view() {
      return (
        <QueryClientProvider client={client}>
          <MemoryRouter>
            <QuestionPage
              jobId={101}
              jobKeyOf={jobKeyOf}
              page={1}
              onPage={() => {}}
              renderActions={() => null}
            />
          </MemoryRouter>
        </QueryClientProvider>
      );
    }
    const { rerender } = render(view());
    await screen.findByRole('button', { name: '다시 시도' });
    await waitFor(() => expect(invalidate).toHaveBeenCalledTimes(1));

    rerender(view());
    rerender(view());

    expect(invalidate).toHaveBeenCalledTimes(1);
  });
});
