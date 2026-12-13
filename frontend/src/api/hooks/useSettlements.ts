import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';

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
  return useQuery({
    queryKey: ['settlements', params],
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

export function useMarkPaid() {
  const result = useActionResult('지급 완료로 표시했습니다.');
  return useMutation({
    mutationFn: (settlementId: number) =>
      api<unknown>(`/api/settlements/${settlementId}/paid`, { method: 'POST' }),
    onSuccess: () => result.succeeded([SETTLEMENTS_KEY]),
    onError: (error) => result.failed(error, [SETTLEMENTS_KEY]),
  });
}
