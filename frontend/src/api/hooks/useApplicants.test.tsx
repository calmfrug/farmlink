import { QueryClientProvider } from '@tanstack/react-query';
import { renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { hasQuery, createTestQueryClient, json, stubSession } from '../../testing/session';
import { useApplicants } from './useApplicants';
import { applicationOf } from '../../testing/fixtures';

describe('useApplicants', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given 응답 항목의 applicant가 null, When 목록을 불러옴, Then 오류가 된다 (ADR-044: 경계에서 맞춘다)', async () => {
    stubSession('USER', ({ method, url }) =>
      method === 'GET' && hasQuery(url, '/api/jobs/101/applications')
        ? Promise.resolve(
            json(200, {
              content: [applicationOf({ applicant: null })],
              page: 0,
              size: 20,
              totalElements: 1,
              totalPages: 1,
            }),
          )
        : undefined,
    );
    const client = createTestQueryClient();
    client.setDefaultOptions({ queries: { retry: false } });
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    );

    const { result } = renderHook(() => useApplicants(101, {}), { wrapper });

    await waitFor(() => expect(result.current.isError).toBe(true));
  });
});
