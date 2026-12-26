import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import { useActionResult } from './useApplications';
import { questionsQueryKey } from './useJobQuestions';
import { useListQuery } from '../listQuery';
import { PENDING_KEY } from './useAdminPending';

const JOBS_KEY = ['admin', 'jobs'] as const;

export function jobKey(id: number): QueryKey {
  return ['admin', 'job', id];
}

export function useAdminJobs(params: QueryValues<'/api/admin/jobs'>) {
  return useListQuery({
    queryKey: [...JOBS_KEY, params],
    queryFn: ({ signal }) => api('GET', '/api/admin/jobs', { query: params, signal }),
  });
}

export function useAdminJob(id: number) {
  return useQuery({
    queryKey: jobKey(id),
    queryFn: ({ signal }) => api('GET', '/api/admin/jobs/{id}', { path: { id }, signal }),
  });
}

function decisionKeys(id: number): readonly QueryKey[] {
  return [JOBS_KEY, jobKey(id), ['jobs'], PENDING_KEY];
}

export function useHideJob(id: number, extraKeys: readonly QueryKey[] = []) {
  const result = useActionResult('공고를 내렸어요', 'form');
  const keys = [...decisionKeys(id), ...extraKeys];
  return useMutation({
    mutationFn: (reason: string) =>
      api('POST', '/api/admin/jobs/{id}/hide', { path: { id }, body: { reason } }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useUnblindJob(id: number, extraKeys: readonly QueryKey[] = []) {
  const result = useActionResult('다시 보이게 했어요');
  const keys = [...decisionKeys(id), ...extraKeys];
  return useMutation({
    mutationFn: () => api('POST', '/api/admin/jobs/{id}/unblind', { path: { id } }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useDeleteQuestionByAdmin(jobId: number) {
  const result = useActionResult('문의를 삭제했어요');
  const keys = [questionsQueryKey(jobId)];
  return useMutation({
    mutationFn: (questionId: number) =>
      api('DELETE', '/api/admin/jobs/{id}/questions/{questionId}', {
        path: { id: jobId, questionId },
      }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
