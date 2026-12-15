import { useQuery, type QueryKey, type UseQueryOptions } from '@tanstack/react-query';

function listIdentity(queryKey: QueryKey): string {
  return JSON.stringify(queryKey.slice(0, -1));
}

export function useListQuery<TData>(options: UseQueryOptions<TData, Error, TData, QueryKey>) {
  const identity = listIdentity(options.queryKey);
  return useQuery({
    ...options,
    placeholderData: (previous, previousQuery) =>
      previousQuery !== undefined && listIdentity(previousQuery.queryKey) === identity
        ? previous
        : undefined,
  });
}
