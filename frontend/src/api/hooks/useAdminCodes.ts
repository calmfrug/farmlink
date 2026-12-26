import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { isStaleOrUnknown } from '../apiError';
import { api } from '../client';
import type { components } from '../schema';
import { refreshCodes, type CodeGroup } from './useCodes';
import { useActionResult } from './useApplications';

export type CreateCodeRequest = components['schemas']['CodeCreateRequest'];
export type UpdateCodeRequest = components['schemas']['CodeUpdateRequest'];
export type AdminCode = components['schemas']['CodeItem'];
export type UseYn = AdminCode['useYn'];

export function useAdminCodes(group: CodeGroup) {
  return useQuery({
    queryKey: ['admin', 'codes', group],
    queryFn: ({ signal }) =>
      api('GET', '/api/admin/codes/{groupCode}', { path: { groupCode: group }, signal }),
  });
}

function useCodeChanged(group: CodeGroup, successMessage: string) {
  const client = useQueryClient();
  const result = useActionResult(successMessage, 'form');
  const keys = [['admin', 'codes', group]];
  return {
    onSuccess: async () => {
      await Promise.all([result.succeeded(keys), refreshCodes(client, group)]);
    },
    onError: async (error: Error) => {
      await Promise.all([
        result.failed(error, keys),
        isStaleOrUnknown(error) ? refreshCodes(client, group) : undefined,
      ]);
    },
  };
}

export function useCreateCode(group: CodeGroup) {
  const changed = useCodeChanged(group, '코드를 추가했어요');
  return useMutation({
    mutationFn: (body: CreateCodeRequest) =>
      api('POST', '/api/admin/codes/{groupCode}', { path: { groupCode: group }, body }),
    ...changed,
  });
}

export type UpdateCode = { code: string; changes: UpdateCodeRequest };

export function useUpdateCode(group: CodeGroup) {
  const changed = useCodeChanged(group, '코드를 수정했어요');
  return useMutation({
    mutationFn: ({ code, changes }: UpdateCode) =>
      api('PATCH', '/api/admin/codes/{groupCode}/{code}', {
        path: { groupCode: group, code },
        body: changes,
      }),
    ...changed,
  });
}
