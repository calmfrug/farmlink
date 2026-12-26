import {
  useInfiniteQuery,
  type InfiniteData,
  type QueryKey,
  type UseInfiniteQueryResult,
} from '@tanstack/react-query';
import { isSameList, refetchesWhenOld } from './listQuery';

type CursorPage = { nextCursor?: string | null };

export type CursorListQuery<TPage> = UseInfiniteQueryResult<InfiniteData<TPage, string | null>>;

const LOADED_PAGES_KEPT_MS = 30 * 60 * 1000;

export function useCursorQuery<TPage extends CursorPage>({
  queryKey,
  fetchPage,
  enabled,
}: {
  queryKey: QueryKey;
  fetchPage: (cursor: string | null, signal: AbortSignal) => Promise<TPage>;
  enabled: boolean;
}): CursorListQuery<TPage> {
  return useInfiniteQuery<
    TPage,
    Error,
    InfiniteData<TPage, string | null>,
    QueryKey,
    string | null
  >({
    queryKey,
    queryFn: ({ pageParam, signal }) => fetchPage(pageParam, signal),
    initialPageParam: null,
    getNextPageParam: (last) => last.nextCursor ?? null,
    enabled,
    gcTime: LOADED_PAGES_KEPT_MS,
    refetchOnMount: refetchesWhenOld,
    refetchOnWindowFocus: refetchesWhenOld,
    placeholderData: (previous, previousQuery) =>
      previousQuery !== undefined && isSameList(previousQuery.queryKey, queryKey)
        ? previous
        : undefined,
  });
}

export function withCursor<TParams extends object>(
  params: TParams,
  cursor: string | null,
): TParams & { cursor?: string } {
  return cursor === null ? params : { ...params, cursor };
}

export function uniqueById<TItem extends { id: number }>(items: readonly TItem[]): TItem[] {
  return [...new Map(items.map((item) => [item.id, item])).values()];
}
