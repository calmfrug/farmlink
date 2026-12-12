import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import type { CodeGroup } from './useCodes';
import { useActionResult } from './useApplications';

type CodeResponse = components['schemas']['CodeItem'];

export type CreateCodeRequest = components['schemas']['CodeCreateRequest'];
export type UpdateCodeRequest = components['schemas']['CodeUpdateRequest'];
export type UseYn = NonNullable<CodeResponse['useYn']>;
export type AdminCode = {
  code: string;
  codeName: string;
  sortOrder: number;
  useYn: UseYn;
};

function isAdminCode(value: CodeResponse): value is AdminCode {
  return (
    typeof value.code === 'string' &&
    typeof value.codeName === 'string' &&
    typeof value.sortOrder === 'number' &&
    (value.useYn === 'Y' || value.useYn === 'N')
  );
}

export function useAdminCodes(group: CodeGroup) {
  return useQuery({
    queryKey: ['admin', 'codes', group],
    queryFn: async (): Promise<AdminCode[]> => {
      const body = await api<CodeResponse[]>(`/api/admin/codes/${group}`);
      if (!Array.isArray(body) || !body.every(isAdminCode)) {
        throw new Error(`GET /api/admin/codes/${group} 응답이 CodeItem 배열이 아닙니다.`);
      }
      return body;
    },
  });
}

function changeKeys(group: CodeGroup): readonly QueryKey[] {
  return [
    ['admin', 'codes', group],
    ['codes', group],
  ];
}

function json(method: 'POST' | 'PATCH', body: CreateCodeRequest | UpdateCodeRequest): RequestInit {
  return { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) };
}

export function useCreateCode(group: CodeGroup) {
  const result = useActionResult('코드를 추가했습니다.', 'form');
  const keys = changeKeys(group);
  return useMutation({
    mutationFn: (body: CreateCodeRequest) =>
      api<unknown>(`/api/admin/codes/${group}`, json('POST', body)),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export type UpdateCode = { code: string; changes: UpdateCodeRequest };

export function useUpdateCode(group: CodeGroup) {
  const result = useActionResult('코드를 수정했습니다.', 'form');
  const keys = changeKeys(group);
  return useMutation({
    mutationFn: ({ code, changes }: UpdateCode) =>
      api<unknown>(`/api/admin/codes/${group}/${code}`, json('PATCH', changes)),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
