import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api, jsonRequest } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type ReviewRequest = components['schemas']['ReviewRequest'];

export type MemberProfileView = components['schemas']['MemberProfile'];
export type ReviewView = components['schemas']['ReviewItem'];
export type ReviewViewPage = components['schemas']['PageResponseReviewItem'];
export type MemberReviewsParams = Readonly<Record<string, string>>;

export function useMemberProfile(id: number) {
  return useQuery({
    queryKey: ['members', id, 'profile'],
    queryFn: () => api<MemberProfileView>(`/api/members/${id}/profile`),
  });
}

export function useMemberReviews(id: number, params: MemberReviewsParams) {
  return useListQuery({
    queryKey: ['members', id, 'reviews', params],
    queryFn: () =>
      api<ReviewViewPage>(`/api/members/${id}/reviews?${new URLSearchParams(params).toString()}`),
  });
}

const REVIEW_KEYS: readonly QueryKey[] = [['applications'], ['members']];

export function useCreateReview(applicationId: number) {
  const result = useActionResult('평가를 저장했어요', 'form');
  return useMutation({
    mutationFn: (body: ReviewRequest) =>
      api<unknown>(`/api/applications/${applicationId}/reviews`, jsonRequest('POST', body)),
    onSuccess: () => {
      void result.succeeded(REVIEW_KEYS);
    },
    onError: (error) => result.failed(error, REVIEW_KEYS),
  });
}
