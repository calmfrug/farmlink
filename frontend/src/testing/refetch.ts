import { act, screen } from '@testing-library/react';
import { json, type renderAt } from './session';

const REFETCH_FAILED = '새 내용을 불러오지 못했어요. 지금 보이는 건 전에 받은 내용이에요.';

export function refetchNotices(): HTMLElement[] {
  return screen.queryAllByText(REFETCH_FAILED);
}

export async function failRefetch({
  client,
  fetchMock,
}: Pick<ReturnType<typeof renderAt>, 'client' | 'fetchMock'>): Promise<void> {
  fetchMock.mockImplementation(() =>
    Promise.resolve(json(503, { code: 'SERVICE_UNAVAILABLE', message: '', fieldErrors: [] })),
  );
  for (const query of client.getQueryCache().getAll()) {
    query.setOptions({ ...query.options, retryDelay: 0 });
  }
  await act(() => client.invalidateQueries());
}
