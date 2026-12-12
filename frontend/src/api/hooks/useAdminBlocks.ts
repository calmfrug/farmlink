import { useMutation, useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { pageOf, type AdminListParams } from './useAdminMembers';
import { postReason, useActionResult } from './useApplications';

type BlockResponse = components['schemas']['BlockItem'];
type BlockPageResponse = components['schemas']['PageResponseBlockItem'];

export type Block = BlockResponse;

export const BLOCKS_KEY = ['admin', 'blocks'] as const;

export function useAdminBlocks(params: AdminListParams) {
  return useQuery({
    queryKey: [...BLOCKS_KEY, params],
    queryFn: async () => {
      const body = await api<BlockPageResponse>(
        `/api/admin/blocks?${new URLSearchParams(params).toString()}`,
      );
      return pageOf(body, (item) => item);
    },
  });
}

export function useReleaseBlock() {
  const result = useActionResult('해제했습니다.', 'form');
  const keys = [BLOCKS_KEY];
  return useMutation({
    mutationFn: ({ id, reason }: { id: number; reason: string }) =>
      api<unknown>(`/api/admin/blocks/${id}/release`, postReason(reason)),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
