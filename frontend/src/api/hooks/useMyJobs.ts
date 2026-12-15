import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { postReason, useActionResult } from './useApplications';
import type { JobCard } from './useJobs';
import { useListQuery } from '../listQuery';

type JobPageResponse = components['schemas']['PageResponseJobSummary'];

export type MyJob = JobCard;
export type MyJobPage = { content: MyJob[]; totalElements: number; totalPages: number };
export type MyJobsParams = Readonly<Record<string, string>>;
export type CancelJob = { jobId: number; reason: string };

async function fetchMyJobs(params: MyJobsParams): Promise<MyJobPage> {
  const body = await api<JobPageResponse>(
    `/api/jobs/mine?${new URLSearchParams(params).toString()}`,
  );
  return {
    content: body.content ?? [],
    totalElements: body.totalElements ?? 0,
    totalPages: body.totalPages ?? 0,
  };
}

export function useMyJobs(params: MyJobsParams) {
  return useListQuery({ queryKey: ['jobs', 'mine', params], queryFn: () => fetchMyJobs(params) });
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
