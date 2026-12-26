import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import { postReason, useActionResult } from './useApplications';
import type { SeekerSearchParams, MySeekerPostPage } from './useSeekerPosts';
import { useListQuery } from '../listQuery';

const ROOT_KEY = ['admin', 'seekerPosts'] as const;

export function useAdminSeekerPosts(params: SeekerSearchParams) {
  return useListQuery({
    queryKey: [...ROOT_KEY, params],
    queryFn: () =>
      api<MySeekerPostPage>(`/api/admin/seeker-posts?${new URLSearchParams(params).toString()}`),
  });
}

export function useUnblindSeekerPost(id: number, extraKeys: readonly QueryKey[] = []) {
  const result = useActionResult('다시 보이게 했어요');
  const keys = [ROOT_KEY, ['seekerPosts'], ...extraKeys];
  return useMutation({
    mutationFn: () => api<unknown>(`/api/admin/seeker-posts/${id}/unblind`, { method: 'POST' }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useHideSeekerPost(id: number, extraKeys: readonly QueryKey[] = []) {
  const result = useActionResult('구직 글을 내렸어요', 'form');
  const keys = [ROOT_KEY, ['seekerPosts'], ...extraKeys];
  return useMutation({
    mutationFn: (reason: string) =>
      api<unknown>(`/api/admin/seeker-posts/${id}/hide`, postReason(reason)),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
