import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type ReviewRequest = components['schemas']['ReviewRequest'];

export type MemberProfileView = components['schemas']['MemberProfile'];
export type ReviewView = components['schemas']['ReviewItem'];

export function useMemberProfile(id: number) {
  return useQuery({
    queryKey: ['members', id, 'profile'],
    queryFn: ({ signal }) => api('GET', '/api/members/{id}/profile', { path: { id }, signal }),
  });
}

export function useMemberReviews(id: number, params: QueryValues<'/api/members/{id}/reviews'>) {
  return useListQuery({
    queryKey: ['members', id, 'reviews', params],
    queryFn: ({ signal }) =>
      api('GET', '/api/members/{id}/reviews', { path: { id }, query: params, signal }),
  });
}

const REVIEW_KEYS: readonly QueryKey[] = [['applications'], ['members']];

export function useCreateReview(applicationId: number) {
  const result = useActionResult('평가를 저장했어요', 'form');
  return useMutation({
    mutationFn: (body: ReviewRequest) =>
      api('POST', '/api/applications/{id}/reviews', { path: { id: applicationId }, body }),
    onSuccess: () => {
      void result.succeeded(REVIEW_KEYS);
    },
    onError: (error) => result.failed(error, REVIEW_KEYS),
  });
}
