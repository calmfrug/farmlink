import { useMutation, useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { pageOf, type AdminListParams } from './useAdminMembers';
import { useActionResult } from './useApplications';
import { RUNNING_REFETCH_MS, useListQuery } from '../listQuery';

type OutboxItemResponse = components['schemas']['OutboxItem'];
type OutboxPageResponse = components['schemas']['PageResponseOutboxItem'];
type OutboxSummaryResponse = components['schemas']['OutboxSummary'];

export type OutboxItem = OutboxItemResponse;
export type OutboxSummary = OutboxSummaryResponse;

export const PUSH_KEY = ['admin', 'push'] as const;

export function usePushSummary() {
  return useQuery({
    queryKey: [...PUSH_KEY, 'summary'],
    queryFn: () => api<OutboxSummaryResponse>('/api/admin/push-outbox/summary'),
    refetchInterval: ({ state }) => ((state.data?.pending ?? 0) > 0 ? RUNNING_REFETCH_MS : false),
  });
}

export function usePushList(params: AdminListParams, sending: boolean) {
  return useListQuery({
    queryKey: [...PUSH_KEY, 'list', params],
    queryFn: async () => {
      const body = await api<OutboxPageResponse>(
        `/api/admin/push-outbox?${new URLSearchParams(params).toString()}`,
      );
      return pageOf(body, (item) => item);
    },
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
    mutationFn: (id: number) =>
      api<OutboxItemResponse>(`/api/admin/push-outbox/${id}/retry`, { method: 'POST' }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
