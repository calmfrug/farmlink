import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type JobQuestionResponse = components['schemas']['JobQuestionItem'];
type JobQuestionPageResponse = components['schemas']['PageResponseJobQuestionItem'];

export type JobQuestion = Omit<
  JobQuestionResponse,
  'id' | 'asker' | 'content' | 'createdAt' | 'answer' | 'answeredAt' | 'deletable'
> & {
  id: number;
  asker: { id: number; name: string };
  content: string;
  createdAt: string;
  answer: string | null;
  answeredAt: string | null;
  deletable: boolean;
};
export type JobQuestionPage = {
  content: JobQuestion[];
  totalElements: number;
  totalPages: number;
};
export type JobQuestionParams = Readonly<Record<string, string>>;

const BLOCKED_MESSAGE = '차단 관계인 회원의 공고에는 문의할 수 없어요';

function parseQuestion(item: JobQuestionResponse): JobQuestion {
  const { id, asker, content, createdAt } = item;
  const askerId = asker?.id;
  const askerName = asker?.name;
  if (
    typeof id !== 'number' ||
    typeof askerId !== 'number' ||
    typeof askerName !== 'string' ||
    typeof content !== 'string' ||
    typeof createdAt !== 'string'
  ) {
    throw new Error(
      'GET /api/jobs/{id}/questions 응답 항목에 id, asker, content, createdAt 중 빠진 값이 있습니다.',
    );
  }
  return {
    ...item,
    id,
    asker: { id: askerId, name: askerName },
    content,
    createdAt,
    answer: item.answer ?? null,
    answeredAt: item.answeredAt ?? null,
    deletable: item.deletable === true,
  };
}

export function questionsQueryKey(jobId: number) {
  return ['jobs', 'questions', jobId] as const;
}

export function useJobQuestions(jobId: number, params: JobQuestionParams) {
  return useListQuery({
    queryKey: [...questionsQueryKey(jobId), params],
    queryFn: async (): Promise<JobQuestionPage> => {
      const body = await api<JobQuestionPageResponse>(
        `/api/jobs/${jobId}/questions?${new URLSearchParams(params).toString()}`,
      );
      return {
        content: (body.content ?? []).map(parseQuestion),
        totalElements: body.totalElements ?? 0,
        totalPages: body.totalPages ?? 0,
      };
    },
  });
}

function json(method: 'POST' | 'PUT', body: unknown): RequestInit {
  return { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) };
}

function keysOf(jobId: number): readonly QueryKey[] {
  return [questionsQueryKey(jobId)];
}

export function useCreateQuestion(jobId: number) {
  const result = useActionResult('문의를 등록했어요', 'action', { BLOCKED: BLOCKED_MESSAGE });
  return useMutation({
    mutationFn: (content: string) =>
      api<unknown>(`/api/jobs/${jobId}/questions`, json('POST', { content })),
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
      api<unknown>(`/api/jobs/${jobId}/questions/${questionId}/answer`, json('PUT', { answer })),
    onSuccess: () => result.succeeded(keysOf(jobId)),
    onError: (error) => result.failed(error, keysOf(jobId)),
  });
}
