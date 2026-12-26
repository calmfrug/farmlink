import { useMutation } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type BlockResponse = components['schemas']['BlockItem'];

export type Block = BlockResponse;

export const BLOCKS_KEY = ['admin', 'blocks'] as const;

export function useAdminBlocks(params: QueryValues<'/api/admin/blocks'>) {
  return useListQuery({
    queryKey: [...BLOCKS_KEY, params],
    queryFn: ({ signal }) => api('GET', '/api/admin/blocks', { query: params, signal }),
  });
}

export function useReleaseBlock() {
  const result = useActionResult('해제했어요', 'form');
  const keys = [BLOCKS_KEY];
  return useMutation({
    mutationFn: ({ id, reason }: { id: number; reason: string }) =>
      api('POST', '/api/admin/blocks/{id}/release', { path: { id }, body: { reason } }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
