import {
  useInfiniteQuery,
  type InfiniteData,
  type QueryKey,
  type UseInfiniteQueryResult,
} from '@tanstack/react-query';
import { isSameList, refetchesOnFocus } from './listQuery';

type CursorPage = { nextCursor?: string | null };

export type CursorListQuery<TPage> = UseInfiniteQueryResult<InfiniteData<TPage, string | null>>;

const LOADED_PAGES_KEPT_MS = 30 * 60 * 1000;

export function useCursorQuery<TPage extends CursorPage>({
  queryKey,
  fetchPage,
  enabled,
}: {
  queryKey: QueryKey;
  fetchPage: (cursor: string | null) => Promise<TPage>;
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
    queryFn: ({ pageParam }) => fetchPage(pageParam),
    initialPageParam: null,
    getNextPageParam: (last) => last.nextCursor ?? null,
    enabled,
    gcTime: LOADED_PAGES_KEPT_MS,
    refetchOnWindowFocus: refetchesOnFocus,
    placeholderData: (previous, previousQuery) =>
      previousQuery !== undefined && isSameList(previousQuery.queryKey, queryKey)
        ? previous
        : undefined,
  });
}

export function withCursor(
  params: Readonly<Record<string, string>>,
  cursor: string | null,
): string {
  return new URLSearchParams(cursor === null ? params : { ...params, cursor }).toString();
}

export function uniqueById<TItem extends { id: number }>(items: readonly TItem[]): TItem[] {
  return [...new Map(items.map((item) => [item.id, item])).values()];
}
