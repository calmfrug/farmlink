import { useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { pageOf, type AdminListParams } from './useAdminMembers';

type ReportResponse = components['schemas']['ReportItem'];
type ReportPageResponse = components['schemas']['PageResponseReportItem'];

export type ReportStatus = NonNullable<ReportResponse['status']>;
export type ReportRow = Omit<ReportResponse, 'id' | 'status'> & {
  id: number;
  status: ReportStatus;
};

export const REPORTS_KEY = ['admin', 'reports'] as const;

function parseReportRow(item: ReportResponse): ReportRow {
  const { id, status } = item;
  if (typeof id !== 'number' || status === undefined) {
    throw new Error('GET /api/admin/reports 응답 항목에 id, status 중 빠진 값이 있습니다.');
  }
  return { ...item, id, status };
}

export function useAdminReports(params: AdminListParams) {
  return useQuery({
    queryKey: [...REPORTS_KEY, params],
    queryFn: async () => {
      const body = await api<ReportPageResponse>(
        `/api/admin/reports?${new URLSearchParams(params).toString()}`,
      );
      return pageOf(body, parseReportRow);
    },
  });
}
