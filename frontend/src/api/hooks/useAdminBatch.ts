import { useMutation, useQuery } from '@tanstack/react-query';
import { api, jsonRequest } from '../client';
import type { components } from '../schema';
import { pageOf, type AdminListParams } from './useAdminMembers';
import { STATS_KEY } from './useAdminStats';
import { useActionResult } from './useApplications';
import { RUNNING_REFETCH_MS, useListQuery } from '../listQuery';

type ExecutionResponse = components['schemas']['BatchExecutionItem'];
type ExecutionPageResponse = components['schemas']['PageResponseBatchExecutionItem'];
type FailedDatesResponse = components['schemas']['BatchFailedDates'];
type BatchRunRequest = components['schemas']['BatchRunRequest'];

export type BatchExecution = ExecutionResponse;

export const BATCH_KEY = ['admin', 'batch'] as const;

export function useBatchExecutions(params: AdminListParams) {
  return useListQuery({
    queryKey: [...BATCH_KEY, params],
    queryFn: async () => {
      const body = await api<ExecutionPageResponse>(
        `/api/admin/batch/executions?${new URLSearchParams(params).toString()}`,
      );
      return pageOf(body, (item) => item);
    },
    refetchInterval: ({ state }) =>
      state.data?.content.some((item) => item.status === 'STARTED') === true
        ? RUNNING_REFETCH_MS
        : false,
  });
}

export function useBatchFailedDates() {
  return useQuery({
    queryKey: [...BATCH_KEY, 'failed-dates'],
    queryFn: () => api<FailedDatesResponse>('/api/admin/batch/failed-dates'),
  });
}

export function useRunBatch() {
  const result = useActionResult('배치를 실행했어요', 'form');
  const keys = [BATCH_KEY, STATS_KEY];
  return useMutation({
    mutationFn: (body: BatchRunRequest) =>
      api<BatchExecution>('/api/admin/batch/daily', jsonRequest('POST', body)),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
