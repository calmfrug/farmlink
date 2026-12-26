import { useMutation, useQuery, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useListQuery } from '../listQuery';
import { useActionResult } from './useApplications';
import { useOfferMutation } from './useSeekerPosts';

export type FavoriteWorker = components['schemas']['FavoriteWorkerItem'];

const ROOT_KEY = ['favoriteWorkers'] as const;
const MY_JOBS_KEY = ['jobs', 'mine'] as const;

export function useFavoriteWorkers(params: QueryValues<'/api/favorite-workers'>) {
  return useListQuery({
    queryKey: [...ROOT_KEY, 'list', params],
    queryFn: ({ signal }) => api('GET', '/api/favorite-workers', { query: params, signal }),
  });
}

export function useFavoriteState(workerId: number, enabled = true) {
  return useQuery({
    queryKey: [...ROOT_KEY, 'state', workerId],
    queryFn: ({ signal }) =>
      api('GET', '/api/favorite-workers/{workerId}/state', { path: { workerId }, signal }),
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
      api('POST', '/api/favorite-workers', {
        body: { workerId },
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
      api('DELETE', '/api/favorite-workers/{workerId}', { path: { workerId } }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useSendFavoriteOffer(workerId: number) {
  return useOfferMutation(
    (body) => api('POST', '/api/favorite-workers/{workerId}/offers', { path: { workerId }, body }),
    [ROOT_KEY],
    [ROOT_KEY, MY_JOBS_KEY],
  );
}

export function useRefreshFavoriteWorkers() {
  const client = useQueryClient();
  return () => void client.invalidateQueries({ queryKey: ROOT_KEY });
}
