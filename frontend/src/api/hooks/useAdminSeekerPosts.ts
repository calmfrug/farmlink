import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';
import { PENDING_KEY } from './useAdminPending';

const ROOT_KEY = ['admin', 'seekerPosts'] as const;

export function useAdminSeekerPosts(params: QueryValues<'/api/admin/seeker-posts'>) {
  return useListQuery({
    queryKey: [...ROOT_KEY, params],
    queryFn: ({ signal }) => api('GET', '/api/admin/seeker-posts', { query: params, signal }),
  });
}

export function useUnblindSeekerPost(id: number, extraKeys: readonly QueryKey[] = []) {
  const result = useActionResult('다시 보이게 했어요');
  const keys = [ROOT_KEY, ['seekerPosts'], PENDING_KEY, ...extraKeys];
  return useMutation({
    mutationFn: () => api('POST', '/api/admin/seeker-posts/{id}/unblind', { path: { id } }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useHideSeekerPost(id: number, extraKeys: readonly QueryKey[] = []) {
  const result = useActionResult('구직 글을 내렸어요', 'form');
  const keys = [ROOT_KEY, ['seekerPosts'], PENDING_KEY, ...extraKeys];
  return useMutation({
    mutationFn: (reason: string) =>
      api('POST', '/api/admin/seeker-posts/{id}/hide', { path: { id }, body: { reason } }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
