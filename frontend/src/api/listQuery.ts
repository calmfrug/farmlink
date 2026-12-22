import { useQuery, type QueryKey, type UseQueryOptions } from '@tanstack/react-query';

function listIdentity(queryKey: QueryKey): string {
  return JSON.stringify(queryKey.slice(0, -1));
}

export function isSameList(previous: QueryKey, current: QueryKey): boolean {
  return listIdentity(previous) === listIdentity(current);
}

export function useListQuery<TData>(options: UseQueryOptions<TData, Error, TData, QueryKey>) {
  return useQuery({
    ...options,
    placeholderData: (previous, previousQuery) =>
      previousQuery !== undefined && isSameList(previousQuery.queryKey, options.queryKey)
        ? previous
        : undefined,
  });
}
