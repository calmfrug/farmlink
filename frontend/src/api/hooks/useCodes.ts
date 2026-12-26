import { useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';

export type CodeGroup = 'REGION' | 'CROP' | 'WORK_TYPE' | 'REPORT_REASON';
export type CodeOption = Pick<components['schemas']['CodeItem'], 'code' | 'codeName'>;

const CODES_KEPT_MS = 10 * 60 * 1000;

export function useCodes(group: CodeGroup) {
  return useQuery({
    queryKey: ['codes', group],
    queryFn: () => api('GET', '/api/codes/{groupCode}', { path: { groupCode: group } }),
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

export function useCodeFilter(group: CodeGroup): CodeFilter {
  const codes = useCodes(group);
  return {
    options: codes.data ?? null,
    isLoading: !codes.isFetched,
    retrying: codes.isFetching,
    retry: () => void codes.refetch(),
  };
}
