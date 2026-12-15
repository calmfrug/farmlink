import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type MemberProfileResponse = components['schemas']['MemberProfile'];
type ReviewItemResponse = components['schemas']['ReviewItem'];
type ReviewPageResponse = components['schemas']['PageResponseReviewItem'];
type ReviewRequest = components['schemas']['ReviewRequest'];

export type MemberProfileView = {
  id: number;
  name: string;
  gradeCode: string;
  avgRating: number | null;
  reviewCount: number;
  completedCount: number;
  noShowCount90d: number;
};
export type ReviewView = {
  id: number;
  reviewerName: string;
  rating: number;
  comment: string | null;
  createdAt: string;
};
export type ReviewViewPage = { content: ReviewView[]; totalElements: number; totalPages: number };
export type MemberReviewsParams = Readonly<Record<string, string>>;

function parseProfile(body: MemberProfileResponse): MemberProfileView {
  const { id, name, gradeCode, reviewCount, completedCount, noShowCount90d } = body;
  if (
    typeof id !== 'number' ||
    typeof name !== 'string' ||
    typeof gradeCode !== 'string' ||
    typeof reviewCount !== 'number' ||
    typeof completedCount !== 'number' ||
    typeof noShowCount90d !== 'number'
  ) {
    throw new Error(
      '회원 프로필 응답에 id, name, gradeCode, reviewCount, completedCount, noShowCount90d 중 빠진 값이 있습니다.',
    );
  }
  return {
    id,
    name,
    gradeCode,
    avgRating: body.avgRating ?? null,
    reviewCount,
    completedCount,
    noShowCount90d,
  };
}

function parseReview(item: ReviewItemResponse): ReviewView {
  const { id, reviewerName, rating, createdAt } = item;
  if (
    typeof id !== 'number' ||
    typeof reviewerName !== 'string' ||
    typeof rating !== 'number' ||
    typeof createdAt !== 'string'
  ) {
    throw new Error('평가 응답에 id, reviewerName, rating, createdAt 중 빠진 값이 있습니다.');
  }
  return { id, reviewerName, rating, comment: item.comment ?? null, createdAt };
}

export function useMemberProfile(id: number) {
  return useQuery({
    queryKey: ['members', id, 'profile'],
    queryFn: async () =>
      parseProfile(await api<MemberProfileResponse>(`/api/members/${id}/profile`)),
  });
}

export function useMemberReviews(id: number, params: MemberReviewsParams) {
  return useListQuery({
    queryKey: ['members', id, 'reviews', params],
    queryFn: async (): Promise<ReviewViewPage> => {
      const body = await api<ReviewPageResponse>(
        `/api/members/${id}/reviews?${new URLSearchParams(params).toString()}`,
      );
      return {
        content: (body.content ?? []).map(parseReview),
        totalElements: body.totalElements ?? 0,
        totalPages: body.totalPages ?? 0,
      };
    },
  });
}

const REVIEW_KEYS: readonly QueryKey[] = [['applications'], ['members']];

export function useCreateReview(applicationId: number) {
  const result = useActionResult('평가를 저장했어요', 'form');
  return useMutation({
    mutationFn: (body: ReviewRequest) =>
      api<unknown>(`/api/applications/${applicationId}/reviews`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      }),
    onSuccess: () => {
      void result.succeeded(REVIEW_KEYS);
    },
    onError: (error) => result.failed(error, REVIEW_KEYS),
  });
}
