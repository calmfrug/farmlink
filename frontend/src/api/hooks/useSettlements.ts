import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type SettlementItemResponse = components['schemas']['SettlementItem'];
type SettlementPageResponse = components['schemas']['PageResponseSettlementItem'];

export type SettlementView = Omit<SettlementItemResponse, 'paidAt'> & { paidAt: string | null };
export type SettlementViewPage = {
  content: SettlementView[];
  totalElements: number;
  totalPages: number;
};
export type SettlementsParams = Readonly<Record<string, string>>;

function parseSettlement(item: SettlementItemResponse): SettlementView {
  return { ...item, paidAt: item.paidAt ?? null };
}

const SETTLEMENTS_KEY: QueryKey = ['settlements'];

export function useSettlements(params: SettlementsParams) {
  return useListQuery({
    queryKey: ['settlements', params['as'], params],
    queryFn: async (): Promise<SettlementViewPage> => {
      const body = await api<SettlementPageResponse>(
        `/api/settlements?${new URLSearchParams(params).toString()}`,
      );
      return {
        content: (body.content ?? []).map(parseSettlement),
        totalElements: body.totalElements ?? 0,
        totalPages: body.totalPages ?? 0,
      };
    },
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
