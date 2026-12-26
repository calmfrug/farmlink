import { useMutation, useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { RUNNING_REFETCH_MS, useListQuery } from '../listQuery';

type OutboxItemResponse = components['schemas']['OutboxItem'];
type OutboxSummaryResponse = components['schemas']['OutboxSummary'];

export type OutboxItem = OutboxItemResponse;
export type OutboxSummary = OutboxSummaryResponse;

export const PUSH_KEY = ['admin', 'push'] as const;

export function usePushSummary() {
  return useQuery({
    queryKey: [...PUSH_KEY, 'summary'],
    queryFn: ({ signal }) => api('GET', '/api/admin/push-outbox/summary', { signal }),
    refetchInterval: ({ state }) => ((state.data?.pending ?? 0) > 0 ? RUNNING_REFETCH_MS : false),
  });
}

export function usePushList(params: QueryValues<'/api/admin/push-outbox'>, sending: boolean) {
  return useListQuery({
    queryKey: [...PUSH_KEY, 'list', params],
    queryFn: ({ signal }) => api('GET', '/api/admin/push-outbox', { query: params, signal }),
    refetchInterval: ({ state }) =>
      sending || state.data?.content.some((item) => item.status === 'PENDING') === true
        ? RUNNING_REFETCH_MS
        : false,
  });
}

export function useRetryPush() {
  const result = useActionResult('다시 보내기를 예약했어요');
  const keys = [PUSH_KEY];
  return useMutation({
    mutationFn: (id: number) => api('POST', '/api/admin/push-outbox/{id}/retry', { path: { id } }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
