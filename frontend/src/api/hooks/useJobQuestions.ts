import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

export type JobQuestion = components['schemas']['JobQuestionItem'];

const BLOCKED_MESSAGE = '차단 관계인 회원의 공고에는 문의할 수 없어요';

export function questionsQueryKey(jobId: number) {
  return ['jobs', 'questions', jobId] as const;
}

export function useJobQuestions(jobId: number, params: QueryValues<'/api/jobs/{id}/questions'>) {
  return useListQuery({
    queryKey: [...questionsQueryKey(jobId), params],
    queryFn: ({ signal }) =>
      api('GET', '/api/jobs/{id}/questions', { path: { id: jobId }, query: params, signal }),
  });
}

function keysOf(jobId: number): readonly QueryKey[] {
  return [questionsQueryKey(jobId)];
}

export function useCreateQuestion(jobId: number) {
  const result = useActionResult('문의를 등록했어요', 'action', { BLOCKED: BLOCKED_MESSAGE });
  return useMutation({
    mutationFn: (content: string) =>
      api('POST', '/api/jobs/{id}/questions', { path: { id: jobId }, body: { content } }),
    onSuccess: () => result.succeeded(keysOf(jobId)),
    onError: (error) => result.failed(error, keysOf(jobId)),
  });
}

export function useDeleteQuestion(jobId: number) {
  const result = useActionResult('문의를 삭제했어요');
  return useMutation({
    mutationFn: (questionId: number) =>
      api('DELETE', '/api/jobs/{id}/questions/{questionId}', { path: { id: jobId, questionId } }),
    onSuccess: () => result.succeeded(keysOf(jobId)),
    onError: (error) => result.failed(error, keysOf(jobId)),
  });
}

export type AnswerQuestion = { questionId: number; answer: string };

export function useAnswerQuestion(jobId: number) {
  const result = useActionResult('답변을 저장했어요');
  return useMutation({
    mutationFn: ({ questionId, answer }: AnswerQuestion) =>
      api('PUT', '/api/jobs/{id}/questions/{questionId}/answer', {
        path: { id: jobId, questionId },
        body: { answer },
      }),
    onSuccess: () => result.succeeded(keysOf(jobId)),
    onError: (error) => result.failed(error, keysOf(jobId)),
  });
}
