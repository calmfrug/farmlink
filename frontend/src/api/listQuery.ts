import { useQuery, type Query, type QueryKey, type UseQueryOptions } from '@tanstack/react-query';

const LIST_KEPT_MS = 60 * 1000;
export const RUNNING_REFETCH_MS = 10 * 1000;

export function refetchesWhenOld({ state }: Pick<Query, 'state'>): boolean {
  return (
    state.status === 'error' ||
    state.isInvalidated ||
    Date.now() - state.dataUpdatedAt >= LIST_KEPT_MS
  );
}

function listIdentity(queryKey: QueryKey): string {
  return JSON.stringify(queryKey.slice(0, -1));
}

export function isSameList(previous: QueryKey, current: QueryKey): boolean {
  return listIdentity(previous) === listIdentity(current);
}

export function useListQuery<TData>(options: UseQueryOptions<TData, Error, TData, QueryKey>) {
  return useQuery({
    refetchOnWindowFocus: refetchesWhenOld,
    ...options,
    placeholderData: (previous, previousQuery) =>
      previousQuery !== undefined && isSameList(previousQuery.queryKey, options.queryKey)
        ? previous
        : undefined,
  });
}
