import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import type { CodeGroup } from './useCodes';
import { useActionResult } from './useApplications';

export type CreateCodeRequest = components['schemas']['CodeCreateRequest'];
export type UpdateCodeRequest = components['schemas']['CodeUpdateRequest'];
export type AdminCode = components['schemas']['CodeItem'];
export type UseYn = AdminCode['useYn'];

export function useAdminCodes(group: CodeGroup) {
  return useQuery({
    queryKey: ['admin', 'codes', group],
    queryFn: () => api('GET', '/api/admin/codes/{groupCode}', { path: { groupCode: group } }),
  });
}

function changeKeys(group: CodeGroup): readonly QueryKey[] {
  return [
    ['admin', 'codes', group],
    ['codes', group],
  ];
}

export function useCreateCode(group: CodeGroup) {
  const result = useActionResult('코드를 추가했어요', 'form');
  const keys = changeKeys(group);
  return useMutation({
    mutationFn: (body: CreateCodeRequest) =>
      api('POST', '/api/admin/codes/{groupCode}', { path: { groupCode: group }, body }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export type UpdateCode = { code: string; changes: UpdateCodeRequest };

export function useUpdateCode(group: CodeGroup) {
  const result = useActionResult('코드를 수정했어요', 'form');
  const keys = changeKeys(group);
  return useMutation({
    mutationFn: ({ code, changes }: UpdateCode) =>
      api('PATCH', '/api/admin/codes/{groupCode}/{code}', {
        path: { groupCode: group, code },
        body: changes,
      }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
