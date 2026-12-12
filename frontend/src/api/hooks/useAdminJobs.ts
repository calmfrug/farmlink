import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { postReason, useActionResult } from './useApplications';
import { questionsQueryKey } from './useJobQuestions';
import { isJobCard, parseJobDetail, type JobSearchParams, type JobSearchResult } from './useJobs';

type JobDetailResponse = components['schemas']['JobDetail'];
type JobPageResponse = components['schemas']['PageResponseJobSummary'];

const JOBS_KEY = ['admin', 'jobs'] as const;

export function jobKey(id: number): QueryKey {
  return ['admin', 'job', id];
}

export function useAdminJobs(params: JobSearchParams) {
  return useQuery({
    queryKey: [...JOBS_KEY, params],
    queryFn: async (): Promise<JobSearchResult> => {
      const body = await api<JobPageResponse>(
        `/api/admin/jobs?${new URLSearchParams(params).toString()}`,
      );
      const content = body.content ?? [];
      if (!content.every(isJobCard)) {
        throw new Error('GET /api/admin/jobs 응답 항목에 id나 status가 없습니다.');
      }
      return { content, totalElements: body.totalElements ?? 0, totalPages: body.totalPages ?? 0 };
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

export function useApproveJob(id: number) {
  const result = useActionResult('승인했습니다.');
  return useMutation({
    mutationFn: () => api<unknown>(`/api/admin/jobs/${id}/approve`, postReason(undefined)),
    onSuccess: () => result.succeeded(decisionKeys(id)),
    onError: (error) => result.failed(error, decisionKeys(id)),
  });
}

export function useRejectJob(id: number) {
  const result = useActionResult('반려했습니다.', 'form');
  return useMutation({
    mutationFn: (reason: string) =>
      api<unknown>(`/api/admin/jobs/${id}/reject`, postReason(reason)),
    onSuccess: () => result.succeeded(decisionKeys(id)),
    onError: (error) => result.failed(error, decisionKeys(id)),
  });
}

export function useDeleteQuestionByAdmin(jobId: number) {
  const result = useActionResult('문의를 삭제했습니다.');
  const keys = [questionsQueryKey(jobId)];
  return useMutation({
    mutationFn: (questionId: number) =>
      api<unknown>(`/api/admin/jobs/${jobId}/questions/${questionId}`, { method: 'DELETE' }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
