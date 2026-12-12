import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';

type SettlementItemResponse = components['schemas']['SettlementItem'];
type SettlementPageResponse = components['schemas']['PageResponseSettlementItem'];

export type SettlementParty = { id: number; name: string };
export type SettlementView = {
  id: number;
  jobTitle: string;
  poster: SettlementParty;
  worker: SettlementParty;
  dailyWage: number;
  workDays: number;
  amount: number;
  status: 'UNPAID' | 'PAID';
  paidAt: string | null;
  createdAt: string;
};
export type SettlementViewPage = {
  content: SettlementView[];
  totalElements: number;
  totalPages: number;
};
export type SettlementsParams = Readonly<Record<string, string>>;

function party(value: components['schemas']['SettlementParty'] | undefined): SettlementParty {
  if (typeof value?.id !== 'number' || typeof value.name !== 'string') {
    throw new Error('정산 응답의 poster, worker에 id, name 중 빠진 값이 있습니다.');
  }
  return { id: value.id, name: value.name };
}

function parseSettlement(item: SettlementItemResponse): SettlementView {
  const { id, jobTitle, dailyWage, workDays, amount, status, createdAt } = item;
  if (
    typeof id !== 'number' ||
    typeof jobTitle !== 'string' ||
    typeof dailyWage !== 'number' ||
    typeof workDays !== 'number' ||
    typeof amount !== 'number' ||
    (status !== 'UNPAID' && status !== 'PAID') ||
    typeof createdAt !== 'string'
  ) {
    throw new Error(
      '정산 응답에 id, jobTitle, dailyWage, workDays, amount, status, createdAt 중 빠진 값이 있습니다.',
    );
  }
  return {
    id,
    jobTitle,
    poster: party(item.poster),
    worker: party(item.worker),
    dailyWage,
    workDays,
    amount,
    status,
    paidAt: item.paidAt ?? null,
    createdAt,
  };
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
