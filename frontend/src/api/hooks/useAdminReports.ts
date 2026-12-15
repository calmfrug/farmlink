import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { pageOf, type AdminListParams } from './useAdminMembers';
import { useActionResult } from './useApplications';
import { BLOCKS_KEY } from './useAdminBlocks';
import { useListQuery } from '../listQuery';

type ReportResponse = components['schemas']['ReportItem'];
type ReportPageResponse = components['schemas']['PageResponseReportItem'];
type DetailResponse = components['schemas']['ReportAdminDetail'];
type PartyResponse = components['schemas']['ReportPartySummary'];
type DealingResponse = components['schemas']['ReportDealing'];
type PastReportResponse = components['schemas']['PastReport'];

export type ReportStatus = ReportResponse['status'];
export type ReportRow = ReportResponse;

export const REPORTS_KEY = ['admin', 'reports'] as const;

export function useAdminReports(params: AdminListParams) {
  return useListQuery({
    queryKey: [...REPORTS_KEY, params],
    queryFn: async () => {
      const body = await api<ReportPageResponse>(
        `/api/admin/reports?${new URLSearchParams(params).toString()}`,
      );
      return pageOf(body, (item) => item);
    },
  });
}

export type ReportParty = PartyResponse;
export type Dealing = DealingResponse;
export type PastReport = PastReportResponse;
export type ReportDetail = DetailResponse;

export function reportKey(id: number): QueryKey {
  return ['admin', 'report', id];
}

export function useAdminReport(id: number) {
  return useQuery({
    queryKey: reportKey(id),
    queryFn: () => api<DetailResponse>(`/api/admin/reports/${id}`),
  });
}

function processKeys(id: number): readonly QueryKey[] {
  return [REPORTS_KEY, reportKey(id), BLOCKS_KEY];
}

function useProcessReport(id: number, action: 'accept' | 'dismiss', message: string) {
  const result = useActionResult(message, 'form');
  const keys = processKeys(id);
  return useMutation({
    mutationFn: (comment: string) =>
      api<unknown>(`/api/admin/reports/${id}/${action}`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ comment }),
      }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useAcceptReport(id: number) {
  return useProcessReport(id, 'accept', '승인했어요');
}

export function useDismissReport(id: number) {
  return useProcessReport(id, 'dismiss', '기각했어요');
}
