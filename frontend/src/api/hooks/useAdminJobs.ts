import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { postReason, useActionResult } from './useApplications';
import { questionsQueryKey } from './useJobQuestions';
import { parseJobDetail, type JobSearchParams, type JobSearchResult } from './useJobs';
import { useListQuery } from '../listQuery';

type JobDetailResponse = components['schemas']['JobDetail'];
type JobPageResponse = components['schemas']['PageResponseJobSummary'];

const JOBS_KEY = ['admin', 'jobs'] as const;

export function jobKey(id: number): QueryKey {
  return ['admin', 'job', id];
}

export function useAdminJobs(params: JobSearchParams) {
  return useListQuery({
    queryKey: [...JOBS_KEY, params],
    queryFn: async (): Promise<JobSearchResult> => {
      const body = await api<JobPageResponse>(
        `/api/admin/jobs?${new URLSearchParams(params).toString()}`,
      );
      return {
        content: body.content ?? [],
        totalElements: body.totalElements ?? 0,
        totalPages: body.totalPages ?? 0,
      };
    },
  });
}

export function useAdminJob(id: number) {
  return useQuery({
    queryKey: jobKey(id),
    queryFn: async () => parseJobDetail(await api<JobDetailResponse>(`/api/admin/jobs/${id}`)),
  });
}

function decisionKeys(id: number): readonly QueryKey[] {
  return [JOBS_KEY, jobKey(id), ['jobs']];
}

export function useHideJob(id: number, extraKeys: readonly QueryKey[] = []) {
  const result = useActionResult('공고를 내렸어요', 'form');
  const keys = [...decisionKeys(id), ...extraKeys];
  return useMutation({
    mutationFn: (reason: string) => api<unknown>(`/api/admin/jobs/${id}/hide`, postReason(reason)),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useUnblindJob(id: number, extraKeys: readonly QueryKey[] = []) {
  const result = useActionResult('다시 보이게 했어요');
  const keys = [...decisionKeys(id), ...extraKeys];
  return useMutation({
    mutationFn: () => api<unknown>(`/api/admin/jobs/${id}/unblind`, { method: 'POST' }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useDeleteQuestionByAdmin(jobId: number) {
  const result = useActionResult('문의를 삭제했어요');
  const keys = [questionsQueryKey(jobId)];
  return useMutation({
    mutationFn: (questionId: number) =>
      api<unknown>(`/api/admin/jobs/${jobId}/questions/${questionId}`, { method: 'DELETE' }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
