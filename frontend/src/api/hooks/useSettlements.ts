import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

export type SettlementView = components['schemas']['SettlementItem'];

const SETTLEMENTS_KEY: QueryKey = ['settlements'];

export function useSettlements(params: QueryValues<'/api/settlements'>) {
  return useListQuery({
    queryKey: ['settlements', params['as'], params],
    queryFn: ({ signal }) => api('GET', '/api/settlements', { query: params, signal }),
  });
}

export function useMarkPaid(hold?: () => Promise<void>) {
  const result = useActionResult('지급 완료로 표시했어요');
  return useMutation({
    mutationFn: (settlementId: number) =>
      api('POST', '/api/settlements/{id}/paid', { path: { id: settlementId } }),
    onSuccess: async () => {
      await hold?.();
      await result.succeeded([SETTLEMENTS_KEY]);
    },
    onError: (error) => result.failed(error, [SETTLEMENTS_KEY]),
  });
}
