import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { pageOf, type AdminListParams } from './useAdminMembers';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type DisputeResponse = components['schemas']['AttendanceDisputeItem'];
type DisputePageResponse = components['schemas']['PageResponseAttendanceDisputeItem'];
type DetailResponse = components['schemas']['AttendanceDisputeAdminDetail'];

export type DisputeRow = DisputeResponse;
export type DisputeDetail = DetailResponse;

export const DISPUTES_KEY = ['admin', 'disputes'] as const;

export function disputeKey(id: number): QueryKey {
  return ['admin', 'dispute', id];
}

export function useAdminDisputes(params: AdminListParams) {
  return useListQuery({
    queryKey: [...DISPUTES_KEY, params],
    queryFn: async () => {
      const body = await api<DisputePageResponse>(
        `/api/admin/attendance-disputes?${new URLSearchParams(params).toString()}`,
      );
      return pageOf(body, (item) => item);
    },
  });
}

export function useAdminDispute(id: number) {
  return useQuery({
    queryKey: disputeKey(id),
    queryFn: () => api<DetailResponse>(`/api/admin/attendance-disputes/${id}`),
  });
}

function useResolve(id: number, action: 'accept' | 'dismiss') {
  const result = useActionResult('처리했어요', 'form');
  const keys = [DISPUTES_KEY, disputeKey(id)] as const;
  return useMutation({
    mutationFn: (comment: string) =>
      api<unknown>(`/api/admin/attendance-disputes/${id}/${action}`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ comment }),
      }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useResolveDispute(id: number) {
  return { accept: useResolve(id, 'accept'), dismiss: useResolve(id, 'dismiss') };
}
