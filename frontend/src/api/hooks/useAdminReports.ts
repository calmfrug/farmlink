import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { BLOCKS_KEY } from './useAdminBlocks';
import { useListQuery } from '../listQuery';
import { PENDING_KEY } from './useAdminPending';

type ReportResponse = components['schemas']['ReportItem'];
type DetailResponse = components['schemas']['ReportAdminDetail'];
type PartyResponse = components['schemas']['ReportPartySummary'];
type DealingResponse = components['schemas']['ReportDealing'];
type PastReportResponse = components['schemas']['PastReport'];

export type ReportStatus = ReportResponse['status'];
export type ReportRow = ReportResponse;

export const REPORTS_KEY = ['admin', 'reports'] as const;

export function useAdminReports(params: QueryValues<'/api/admin/reports'>) {
  return useListQuery({
    queryKey: [...REPORTS_KEY, params],
    queryFn: ({ signal }) => api('GET', '/api/admin/reports', { query: params, signal }),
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
    queryFn: ({ signal }) => api('GET', '/api/admin/reports/{id}', { path: { id }, signal }),
  });
}

function processKeys(id: number): readonly QueryKey[] {
  return [REPORTS_KEY, reportKey(id), BLOCKS_KEY, PENDING_KEY];
}

function useProcessReport(id: number, action: 'accept' | 'dismiss', message: string) {
  const result = useActionResult(message, 'form');
  const keys = processKeys(id);
  return useMutation({
    mutationFn: (comment: string) =>
      api('POST', `/api/admin/reports/{id}/${action}`, { path: { id }, body: { comment } }),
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
