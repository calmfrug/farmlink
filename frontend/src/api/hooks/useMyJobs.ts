import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { postReason, useActionResult } from './useApplications';
import type { JobCard } from './useJobs';
import { useListQuery } from '../listQuery';

export type MyJob = JobCard;
export type MyJobPage = components['schemas']['PageResponseJobSummary'];
export type MyJobsParams = Readonly<Record<string, string>>;
export type CancelJob = { jobId: number; reason: string };

export function useMyJobs(params: MyJobsParams) {
  return useListQuery({
    queryKey: ['jobs', 'mine', params],
    queryFn: () => api<MyJobPage>(`/api/jobs/mine?${new URLSearchParams(params).toString()}`),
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
    mutationFn: (jobId: number) => api<null>(`/api/jobs/${jobId}`, { method: 'DELETE' }),
    onSuccess: () => result.succeeded(DELETE_KEYS),
    onError: (error) => result.failed(error, DELETE_KEYS),
  });
}

export function useCancelJob() {
  const result = useActionResult('공고를 취소했어요', 'form');
  return useMutation({
    mutationFn: ({ jobId, reason }: CancelJob) =>
      api<unknown>(`/api/jobs/${jobId}/cancel`, postReason(reason)),
    onSuccess: (_data, { jobId }) => result.succeeded(cancelKeys(jobId)),
    onError: (error, { jobId }) => result.failed(error, cancelKeys(jobId)),
  });
}
