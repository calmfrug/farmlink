import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

export type SettlementView = components['schemas']['SettlementItem'];
export type SettlementViewPage = components['schemas']['PageResponseSettlementItem'];
export type SettlementsParams = Readonly<Record<string, string>>;

const SETTLEMENTS_KEY: QueryKey = ['settlements'];

export function useSettlements(params: SettlementsParams) {
  return useListQuery({
    queryKey: ['settlements', params['as'], params],
    queryFn: () =>
      api<SettlementViewPage>(`/api/settlements?${new URLSearchParams(params).toString()}`),
  });
}

export function useMarkPaid(hold?: () => Promise<void>) {
  const result = useActionResult('지급 완료로 표시했어요');
  return useMutation({
    mutationFn: (settlementId: number) =>
      api<unknown>(`/api/settlements/${settlementId}/paid`, { method: 'POST' }),
    onSuccess: async () => {
      await hold?.();
      await result.succeeded([SETTLEMENTS_KEY]);
    },
    onError: (error) => result.failed(error, [SETTLEMENTS_KEY]),
  });
}
