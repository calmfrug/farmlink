import { useMutation, useQuery, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { isStaleOrUnknown as refreshesData } from '../apiError';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useCursorQuery, withCursor } from '../cursorQuery';
import { useListQuery } from '../listQuery';
import { jobDetailQueryKey } from './useJobs';

export type SeekerPostDetail = components['schemas']['SeekerPostDetail'];
export type SeekerPostSummary = components['schemas']['SeekerPostSummary'];
export type SeekerPostRequest = components['schemas']['SeekerPostRequest'];
export type SeekerPostUpdateRequest = components['schemas']['SeekerPostUpdateRequest'];

const ROOT_KEY = ['seekerPosts'] as const;
const MINE_KEY = ['seekerPosts', 'mine'] as const;
const MY_JOBS_KEY = ['jobs', 'mine'] as const;

function detailKey(id: number) {
  return ['seekerPosts', 'detail', id] as const;
}

function useInvalidate() {
  const client = useQueryClient();
  return async (keys: readonly QueryKey[]): Promise<void> => {
    await Promise.all(keys.map((queryKey) => client.invalidateQueries({ queryKey })));
  };
}

export function useSeekerPostDetail(id: number) {
  return useQuery({
    queryKey: detailKey(id),
    queryFn: ({ signal }) => api('GET', '/api/seeker-posts/{id}', { path: { id }, signal }),
  });
}

export type SeekerSearchPage = components['schemas']['CursorPageSeekerPostSummary'];

export function useSeekerPostSearch(params: QueryValues<'/api/seeker-posts'>, enabled: boolean) {
  return useCursorQuery({
    queryKey: [...ROOT_KEY, 'search', params],
    fetchPage: (cursor, signal) =>
      api('GET', '/api/seeker-posts', { query: withCursor(params, cursor), signal }),
    enabled,
  });
}

export function useOfferMutation(
  send: (body: components['schemas']['JobOfferRequest']) => Promise<unknown>,
  successKeys: readonly QueryKey[],
  staleKeys: readonly QueryKey[],
) {
  const result = useActionResult('일을 제안했어요. 작업자가 응답하면 알림이 와요.');
  const invalidate = useInvalidate();
  return useMutation({
    mutationFn: send,
    onSuccess: () => result.succeeded(successKeys),
    onError: async (error, { jobPostId }) => {
      if (refreshesData(error)) {
        await invalidate([...staleKeys, jobDetailQueryKey(jobPostId)]);
      }
    },
  });
}

export function useSendOffer(postId: number) {
  return useOfferMutation(
    (body) => api('POST', '/api/seeker-posts/{id}/offers', { path: { id: postId }, body }),
    [detailKey(postId)],
    [detailKey(postId), MY_JOBS_KEY],
  );
}

export function useMySeekerPosts(params: QueryValues<'/api/seeker-posts/mine'>) {
  return useListQuery({
    queryKey: [...MINE_KEY, params],
    queryFn: ({ signal }) => api('GET', '/api/seeker-posts/mine', { query: params, signal }),
  });
}

function useSeekerPostChange<V>(
  keys: readonly QueryKey[],
  send: (variables: V) => Promise<SeekerPostDetail>,
) {
  const invalidate = useInvalidate();
  return useMutation({
    mutationFn: send,
    onSuccess: () => invalidate(keys),
    onError: async (error) => {
      if (refreshesData(error)) {
        await invalidate(keys);
      }
    },
  });
}

export function useCreateSeekerPost() {
  return useSeekerPostChange([MINE_KEY], (body: SeekerPostRequest) =>
    api('POST', '/api/seeker-posts', { body }),
  );
}

export function useUpdateSeekerPost(id: number) {
  return useSeekerPostChange([detailKey(id), MINE_KEY], (body: SeekerPostUpdateRequest) =>
    api('PATCH', '/api/seeker-posts/{id}', { path: { id }, body }),
  );
}

export function useCloseSeekerPost() {
  const result = useActionResult('구직 글을 마감했어요');
  const keys = [ROOT_KEY];
  return useMutation({
    mutationFn: (id: number) => api('POST', '/api/seeker-posts/{id}/close', { path: { id } }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
