import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api, jsonRequest } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

export type JobQuestion = components['schemas']['JobQuestionItem'];
export type JobQuestionPage = components['schemas']['PageResponseJobQuestionItem'];
export type JobQuestionParams = Readonly<Record<string, string>>;

const BLOCKED_MESSAGE = '차단 관계인 회원의 공고에는 문의할 수 없어요';

export function questionsQueryKey(jobId: number) {
  return ['jobs', 'questions', jobId] as const;
}

export function useJobQuestions(jobId: number, params: JobQuestionParams) {
  return useListQuery({
    queryKey: [...questionsQueryKey(jobId), params],
    queryFn: () =>
      api<JobQuestionPage>(
        `/api/jobs/${jobId}/questions?${new URLSearchParams(params).toString()}`,
      ),
  });
}

function keysOf(jobId: number): readonly QueryKey[] {
  return [questionsQueryKey(jobId)];
}

export function useCreateQuestion(jobId: number) {
  const result = useActionResult('문의를 등록했어요', 'action', { BLOCKED: BLOCKED_MESSAGE });
  return useMutation({
    mutationFn: (content: string) =>
      api<unknown>(`/api/jobs/${jobId}/questions`, jsonRequest('POST', { content })),
    onSuccess: () => result.succeeded(keysOf(jobId)),
    onError: (error) => result.failed(error, keysOf(jobId)),
  });
}

export function useDeleteQuestion(jobId: number) {
  const result = useActionResult('문의를 삭제했어요');
  return useMutation({
    mutationFn: (questionId: number) =>
      api<unknown>(`/api/jobs/${jobId}/questions/${questionId}`, { method: 'DELETE' }),
    onSuccess: () => result.succeeded(keysOf(jobId)),
    onError: (error) => result.failed(error, keysOf(jobId)),
  });
}

export type AnswerQuestion = { questionId: number; answer: string };

export function useAnswerQuestion(jobId: number) {
  const result = useActionResult('답변을 저장했어요');
  return useMutation({
    mutationFn: ({ questionId, answer }: AnswerQuestion) =>
      api<unknown>(
        `/api/jobs/${jobId}/questions/${questionId}/answer`,
        jsonRequest('PUT', { answer }),
      ),
    onSuccess: () => result.succeeded(keysOf(jobId)),
    onError: (error) => result.failed(error, keysOf(jobId)),
  });
}
