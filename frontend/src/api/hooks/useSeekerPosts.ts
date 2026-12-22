import { useMutation, useQuery, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { isStaleOrUnknown as refreshesData } from '../apiError';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useCursorQuery, withCursor } from '../cursorQuery';
import { useListQuery } from '../listQuery';

export type SeekerPostDetail = components['schemas']['SeekerPostDetail'];
export type SeekerPostSummary = components['schemas']['SeekerPostSummary'];
export type SeekerPostRequest = components['schemas']['SeekerPostRequest'];
export type SeekerPostUpdateRequest = components['schemas']['SeekerPostUpdateRequest'];
export type MySeekerPostPage = {
  content: SeekerPostSummary[];
  totalElements: number;
  totalPages: number;
};
export type MySeekerPostsParams = Readonly<Record<string, string>>;

const ROOT_KEY = ['seekerPosts'] as const;
const MINE_KEY = ['seekerPosts', 'mine'] as const;
const MY_JOBS_KEY = ['jobs', 'mine'] as const;

function detailKey(id: number) {
  return ['seekerPosts', 'detail', id] as const;
}

function jsonRequest(method: 'POST' | 'PATCH', body: SeekerPostRequest | SeekerPostUpdateRequest) {
  return { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) };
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
    queryFn: () => api<SeekerPostDetail>(`/api/seeker-posts/${id}`),
  });
}

export type SeekerSearchParams = Readonly<Record<string, string>>;
export type SeekerSearchPage = { content: SeekerPostSummary[]; nextCursor: string | null };

export function useSeekerPostSearch(params: SeekerSearchParams, enabled: boolean) {
  return useCursorQuery({
    queryKey: [...ROOT_KEY, 'search', params],
    fetchPage: async (cursor): Promise<SeekerSearchPage> => {
      const body = await api<components['schemas']['CursorPageSeekerPostSummary']>(
        `/api/seeker-posts?${withCursor(params, cursor)}`,
      );
      return { content: body.content ?? [], nextCursor: body.nextCursor ?? null };
    },
    enabled,
  });
}

export function useOfferMutation(
  path: string,
  successKeys: readonly QueryKey[],
  staleKeys: readonly QueryKey[],
) {
  const result = useActionResult('일을 제안했어요. 작업자가 응답하면 알림이 와요.');
  const invalidate = useInvalidate();
  return useMutation({
    mutationFn: (body: components['schemas']['JobOfferRequest']) =>
      api<unknown>(path, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      }),
    onSuccess: () => result.succeeded(successKeys),
    onError: async (error) => {
      if (refreshesData(error)) {
        await invalidate(staleKeys);
      }
    },
  });
}

export function useSendOffer(postId: number) {
  return useOfferMutation(
    `/api/seeker-posts/${postId}/offers`,
    [detailKey(postId)],
    [detailKey(postId), MY_JOBS_KEY],
  );
}

export function useMySeekerPosts(params: MySeekerPostsParams) {
  return useListQuery({
    queryKey: [...MINE_KEY, params],
    queryFn: async (): Promise<MySeekerPostPage> => {
      const body = await api<components['schemas']['PageResponseSeekerPostSummary']>(
        `/api/seeker-posts/mine?${new URLSearchParams(params).toString()}`,
      );
      return {
        content: body.content ?? [],
        totalElements: body.totalElements ?? 0,
        totalPages: body.totalPages ?? 0,
      };
    },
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
    api<SeekerPostDetail>('/api/seeker-posts', jsonRequest('POST', body)),
  );
}

export function useUpdateSeekerPost(id: number) {
  return useSeekerPostChange([detailKey(id), MINE_KEY], (body: SeekerPostUpdateRequest) =>
    api<SeekerPostDetail>(`/api/seeker-posts/${id}`, jsonRequest('PATCH', body)),
  );
}

export function useCloseSeekerPost() {
  const result = useActionResult('구직 글을 마감했어요');
  const keys = [ROOT_KEY];
  return useMutation({
    mutationFn: (id: number) =>
      api<SeekerPostDetail>(`/api/seeker-posts/${id}/close`, { method: 'POST' }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
