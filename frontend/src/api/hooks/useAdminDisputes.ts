import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';
import { PENDING_KEY } from './useAdminPending';

type DisputeResponse = components['schemas']['AttendanceDisputeItem'];
type DetailResponse = components['schemas']['AttendanceDisputeAdminDetail'];

export type DisputeRow = DisputeResponse;
export type DisputeDetail = DetailResponse;

export const DISPUTES_KEY = ['admin', 'disputes'] as const;

export function disputeKey(id: number): QueryKey {
  return ['admin', 'dispute', id];
}

export function useAdminDisputes(params: QueryValues<'/api/admin/attendance-disputes'>) {
  return useListQuery({
    queryKey: [...DISPUTES_KEY, params],
    queryFn: ({ signal }) =>
      api('GET', '/api/admin/attendance-disputes', { query: params, signal }),
  });
}

export function useAdminDispute(id: number) {
  return useQuery({
    queryKey: disputeKey(id),
    queryFn: ({ signal }) =>
      api('GET', '/api/admin/attendance-disputes/{id}', { path: { id }, signal }),
  });
}

function useResolve(id: number, action: 'accept' | 'dismiss') {
  const result = useActionResult('처리했어요', 'form');
  const keys = [DISPUTES_KEY, disputeKey(id), PENDING_KEY] as const;
  return useMutation({
    mutationFn: (comment: string) =>
      api('POST', `/api/admin/attendance-disputes/{id}/${action}`, {
        path: { id },
        body: { comment },
      }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useResolveDispute(id: number) {
  return { accept: useResolve(id, 'accept'), dismiss: useResolve(id, 'dismiss') };
}
