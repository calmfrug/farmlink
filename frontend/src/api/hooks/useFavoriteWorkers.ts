import { useMutation, useQuery, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useListQuery } from '../listQuery';
import { useActionResult } from './useApplications';
import { useOfferMutation } from './useSeekerPosts';

type FavoriteWorkerItemResponse = components['schemas']['FavoriteWorkerItem'];
type FavoriteWorkerPageResponse = components['schemas']['PageResponseFavoriteWorkerItem'];
type FavoriteStateResponse = components['schemas']['FavoriteState'];
type FavoriteWorkerAddRequest = components['schemas']['FavoriteWorkerAddRequest'];

export type FavoriteWorker = FavoriteWorkerItemResponse;
export type FavoriteWorkerPage = {
  content: FavoriteWorker[];
  totalElements: number;
  totalPages: number;
};
export type FavoriteWorkersParams = Readonly<Record<string, string>>;

const ROOT_KEY = ['favoriteWorkers'] as const;
const MY_JOBS_KEY = ['jobs', 'mine'] as const;

export function useFavoriteWorkers(params: FavoriteWorkersParams) {
  return useListQuery({
    queryKey: [...ROOT_KEY, 'list', params],
    queryFn: async (): Promise<FavoriteWorkerPage> => {
      const body = await api<FavoriteWorkerPageResponse>(
        `/api/favorite-workers?${new URLSearchParams(params).toString()}`,
      );
      return {
        content: body.content ?? [],
        totalElements: body.totalElements ?? 0,
        totalPages: body.totalPages ?? 0,
      };
    },
  });
}

export function useFavoriteState(workerId: number, enabled = true) {
  return useQuery({
    queryKey: [...ROOT_KEY, 'state', workerId],
    queryFn: () => api<FavoriteStateResponse>(`/api/favorite-workers/${workerId}/state`),
    enabled,
  });
}

export function useAddFavoriteWorker() {
  const result = useActionResult('다시 부르기에 담았어요', 'action', {}, [
    'INVALID_STATE',
    'BLOCKED',
    'DUPLICATE',
  ]);
  const keys: readonly QueryKey[] = [ROOT_KEY];
  return useMutation({
    mutationFn: (workerId: number) =>
      api<FavoriteWorker>('/api/favorite-workers', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ workerId } satisfies FavoriteWorkerAddRequest),
      }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useRemoveFavoriteWorker() {
  const result = useActionResult('다시 부르기에서 뺐어요');
  const keys: readonly QueryKey[] = [ROOT_KEY];
  return useMutation({
    mutationFn: (workerId: number) =>
      api<unknown>(`/api/favorite-workers/${workerId}`, { method: 'DELETE' }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useSendFavoriteOffer(workerId: number) {
  return useOfferMutation(
    `/api/favorite-workers/${workerId}/offers`,
    [ROOT_KEY],
    [ROOT_KEY, MY_JOBS_KEY],
  );
}

export function useRefreshFavoriteWorkers() {
  const client = useQueryClient();
  return () => void client.invalidateQueries({ queryKey: ROOT_KEY });
}
