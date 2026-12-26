import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import { useActionResult } from './useApplications';
import type { JobCard } from './useJobs';
import { useListQuery } from '../listQuery';

export type MyJob = JobCard;
export type CancelJob = { jobId: number; reason: string };

export function useMyJobs(params: QueryValues<'/api/jobs/mine'>) {
  return useListQuery({
    queryKey: ['jobs', 'mine', params],
    queryFn: ({ signal }) => api('GET', '/api/jobs/mine', { query: params, signal }),
  });
}

export function useMyOpenDates(enabled: boolean) {
  return useListQuery({
    queryKey: ['jobs', 'mine', 'openDates'],
    queryFn: ({ signal }) => api('GET', '/api/jobs/mine/open-dates', { signal }),
    enabled,
  });
}

const DELETE_KEYS: readonly QueryKey[] = [
  ['jobs', 'mine'],
  ['jobs', 'search'],
];

function cancelKeys(jobId: number): readonly QueryKey[] {
  return [['jobs'], ['applications', 'byJob', jobId], ['settlements']];
}

export function useDeleteJob() {
  const result = useActionResult('공고를 삭제했어요');
  return useMutation({
    mutationFn: (jobId: number) => api('DELETE', '/api/jobs/{id}', { path: { id: jobId } }),
    onSuccess: () => result.succeeded(DELETE_KEYS),
    onError: (error) => result.failed(error, DELETE_KEYS),
  });
}

export function useCancelJob() {
  const result = useActionResult('공고를 취소했어요', 'form');
  return useMutation({
    mutationFn: ({ jobId, reason }: CancelJob) =>
      api('POST', '/api/jobs/{id}/cancel', { path: { id: jobId }, body: { reason } }),
    onSuccess: (_data, { jobId }) => result.succeeded(cancelKeys(jobId)),
    onError: (error, { jobId }) => result.failed(error, cancelKeys(jobId)),
  });
}
