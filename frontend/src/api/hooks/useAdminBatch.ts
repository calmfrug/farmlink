import { useMutation, useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { STATS_KEY } from './useAdminStats';
import { useActionResult } from './useApplications';
import { RUNNING_REFETCH_MS, useListQuery } from '../listQuery';

type ExecutionResponse = components['schemas']['BatchExecutionItem'];
type BatchRunRequest = components['schemas']['BatchRunRequest'];

export type BatchExecution = ExecutionResponse;

export const BATCH_KEY = ['admin', 'batch'] as const;

export function useBatchExecutions(params: QueryValues<'/api/admin/batch/executions'>) {
  return useListQuery({
    queryKey: [...BATCH_KEY, params],
    queryFn: ({ signal }) => api('GET', '/api/admin/batch/executions', { query: params, signal }),
    refetchInterval: ({ state }) =>
      state.data?.content.some((item) => item.status === 'STARTED') === true
        ? RUNNING_REFETCH_MS
        : false,
  });
}

export function useBatchFailedDates() {
  return useQuery({
    queryKey: [...BATCH_KEY, 'failed-dates'],
    queryFn: ({ signal }) => api('GET', '/api/admin/batch/failed-dates', { signal }),
  });
}

export function useRunBatch() {
  const result = useActionResult('배치를 실행했어요', 'form');
  const keys = [BATCH_KEY, STATS_KEY];
  return useMutation({
    mutationFn: (body: BatchRunRequest) => api('POST', '/api/admin/batch/daily', { body }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
