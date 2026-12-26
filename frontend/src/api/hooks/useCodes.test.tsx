import { QueryClientProvider, type QueryClient } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ToastProvider } from '../../components/Toast';
import { createTestQueryClient, requestsOf, json, stubSession } from '../../testing/session';
import { useCreateCode } from './useAdminCodes';
import { useCodes } from './useCodes';
import type { components } from '../schema';
import { codeItem } from '../../testing/codes';

const REGIONS = [codeItem('REGION', '47', '경북')] satisfies components['schemas']['CodeItem'][];
const TEN_MINUTES = 10 * 60 * 1000;

function wrapperFor(client: QueryClient) {
  return ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>
      <ToastProvider>{children}</ToastProvider>
    </QueryClientProvider>
  );
}

function setup() {
  const fetchMock = stubSession('ADMIN', ({ method, url }) => {
    if (url === '/api/codes/REGION') {
      return Promise.resolve(json(200, REGIONS));
    }
    return method === 'POST' && url === '/api/admin/codes/REGION'
      ? Promise.resolve(json(201, REGIONS[0]))
      : undefined;
  });
  const codeRequests = () =>
    requestsOf(fetchMock).filter((line) => line === 'GET /api/codes/REGION').length;
  return { wrapper: wrapperFor(createTestQueryClient()), codeRequests };
}

describe('useCodes', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-12T03:00:00Z') });
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it.each([
    ['10분이 되기 전', TEN_MINUTES - 1, 1],
    ['10분이 지난 뒤', TEN_MINUTES, 2],
  ])(
    '(ID 없음) Given 받은 코드, When %s 다른 화면이 같은 코드를 씀, Then 요청은 모두 %i ms 뒤 %i번이다',
    async (_name, elapsed, requests) => {
      const { wrapper, codeRequests } = setup();
      const first = renderHook(() => useCodes('REGION'), { wrapper });
      await waitFor(() => expect(first.result.current.data).toEqual(REGIONS));

      vi.setSystemTime(Date.now() + elapsed);
      const second = renderHook(() => useCodes('REGION'), { wrapper });
      await waitFor(() => expect(second.result.current.isFetching).toBe(false));

      expect(codeRequests()).toBe(requests);
    },
  );

  it('[ADM-01] Given 방금 받은 코드, When 관리자가 그 그룹에 코드를 더함, Then 10분을 기다리지 않고 다시 받는다', async () => {
    const { wrapper, codeRequests } = setup();
    const { result } = renderHook(
      () => ({ codes: useCodes('REGION'), create: useCreateCode('REGION') }),
      { wrapper },
    );
    await waitFor(() => expect(result.current.codes.data).toEqual(REGIONS));

    act(() => result.current.create.mutate({ code: '48', codeName: '경남', sortOrder: 2 }));

    await waitFor(() => expect(codeRequests()).toBe(2));
  });
});
