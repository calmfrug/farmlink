import { useQuery } from '@tanstack/react-query';
import { api } from '../client';

export type CodeGroup = 'REGION' | 'CROP' | 'WORK_TYPE' | 'REPORT_REASON';
export type CodeOption = { code: string; codeName: string };

function isCodeOption(value: unknown): value is CodeOption {
  return (
    typeof value === 'object' &&
    value !== null &&
    'code' in value &&
    typeof value.code === 'string' &&
    'codeName' in value &&
    typeof value.codeName === 'string'
  );
}

async function fetchCodes(group: CodeGroup): Promise<CodeOption[]> {
  const body = await api<unknown>(`/api/codes/${group}`);
  if (!Array.isArray(body) || !body.every(isCodeOption)) {
    throw new Error(`GET /api/codes/${group} 응답이 CodeItem 배열이 아닙니다.`);
  }
  return body.map(({ code, codeName }) => ({ code, codeName }));
}

const CODES_KEPT_MS = 10 * 60 * 1000;

export function useCodes(group: CodeGroup) {
  return useQuery({
    queryKey: ['codes', group],
    queryFn: () => fetchCodes(group),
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
