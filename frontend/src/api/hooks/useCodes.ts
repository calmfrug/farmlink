import { useQuery, type QueryClient } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';

export type CodeGroup = 'REGION' | 'CROP' | 'WORK_TYPE' | 'REPORT_REASON';
export type CodeOption = Pick<components['schemas']['CodeItem'], 'code' | 'codeName'>;

const CODES_KEPT_MS = 10 * 60 * 1000;

function fetchCodes(group: CodeGroup, options: { signal?: AbortSignal; cache?: RequestCache }) {
  return api('GET', '/api/codes/{groupCode}', { path: { groupCode: group }, ...options });
}

export async function refreshCodes(client: QueryClient, group: CodeGroup): Promise<void> {
  await fetchCodes(group, { cache: 'reload' }).catch(() => undefined);
  await client.invalidateQueries({ queryKey: ['codes', group] });
}

export function useCodes(group: CodeGroup) {
  return useQuery({
    queryKey: ['codes', group],
    queryFn: ({ signal }) => fetchCodes(group, { signal }),
    staleTime: CODES_KEPT_MS,
    gcTime: CODES_KEPT_MS,
  });
}

export type CodeFilter = {
  options: CodeOption[] | null;
  isLoading: boolean;
  retrying: boolean;
  retry: () => void;
};

export function waitsForCodes<K extends string>(
  codes: Readonly<Record<K, CodeFilter>>,
  keys: readonly K[],
  search: URLSearchParams,
): boolean {
  return keys.some((key) => codes[key].isLoading && Boolean(search.get(key)));
}

export function useCodeFilter(group: CodeGroup): CodeFilter {
  const codes = useCodes(group);
  return {
    options: codes.data ?? null,
    isLoading: !codes.isFetched,
    retrying: codes.isFetching,
    retry: () => void codes.refetch(),
  };
}
