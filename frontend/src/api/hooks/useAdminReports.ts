import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { pageOf, type AdminListParams, type MemberStatus } from './useAdminMembers';
import { useActionResult } from './useApplications';
import { BLOCKS_KEY } from './useAdminBlocks';

type ReportResponse = components['schemas']['ReportItem'];
type ReportPageResponse = components['schemas']['PageResponseReportItem'];
type DetailResponse = components['schemas']['ReportAdminDetail'];
type PartyResponse = components['schemas']['ReportPartySummary'];
type DealingResponse = components['schemas']['ReportDealing'];
type PastReportResponse = components['schemas']['PastReport'];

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

export type ReportParty = { id: number; name: string; status: MemberStatus; gradeCode?: string };
export type Dealing = Omit<DealingResponse, 'applicationId' | 'status' | 'reporterRole'> & {
  applicationId: number;
  status: NonNullable<DealingResponse['status']>;
  reporterRole: NonNullable<DealingResponse['reporterRole']>;
};
export type PastReport = Omit<PastReportResponse, 'id' | 'status' | 'direction'> & {
  id: number;
  status: ReportStatus;
  direction: NonNullable<PastReportResponse['direction']>;
};
export type ReportDetail = Omit<
  DetailResponse,
  'id' | 'status' | 'reporter' | 'target' | 'dealings' | 'pastReports'
> & {
  id: number;
  status: ReportStatus;
  reporter: ReportParty;
  target: ReportParty;
  dealings: Dealing[];
  pastReports: PastReport[];
};

const DETAIL_SOURCE = 'GET /api/admin/reports/{id}';

function missing(what: string): Error {
  return new Error(`${DETAIL_SOURCE} 응답에 ${what}가 빠졌습니다.`);
}

function parseParty(party: PartyResponse | undefined, label: string): ReportParty {
  if (
    party === undefined ||
    typeof party.id !== 'number' ||
    typeof party.name !== 'string' ||
    party.status === undefined
  ) {
    throw missing(`${label}의 id, name, status`);
  }
  const { id, name, status, gradeCode } = party;
  return gradeCode === undefined ? { id, name, status } : { id, name, status, gradeCode };
}

function parseDealing(item: DealingResponse): Dealing {
  const { applicationId, status, reporterRole } = item;
  if (typeof applicationId !== 'number' || status === undefined || reporterRole === undefined) {
    throw missing('dealings 항목의 applicationId, status, reporterRole');
  }
  return { ...item, applicationId, status, reporterRole };
}

function parsePastReport(item: PastReportResponse): PastReport {
  const { id, status, direction } = item;
  if (typeof id !== 'number' || status === undefined || direction === undefined) {
    throw missing('pastReports 항목의 id, status, direction');
  }
  return { ...item, id, status, direction };
}

function parseDetail(body: DetailResponse): ReportDetail {
  const { id, status } = body;
  if (typeof id !== 'number' || status === undefined) {
    throw missing('id, status');
  }
  return {
    ...body,
    id,
    status,
    reporter: parseParty(body.reporter, 'reporter'),
    target: parseParty(body.target, 'target'),
    dealings: (body.dealings ?? []).map(parseDealing),
    pastReports: (body.pastReports ?? []).map(parsePastReport),
  };
}

export function reportKey(id: number): QueryKey {
  return ['admin', 'report', id];
}

export function useAdminReport(id: number) {
  return useQuery({
    queryKey: reportKey(id),
    queryFn: async () => parseDetail(await api<DetailResponse>(`/api/admin/reports/${id}`)),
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
  return useProcessReport(id, 'accept', '승인했습니다.');
}

export function useDismissReport(id: number) {
  return useProcessReport(id, 'dismiss', '기각했습니다.');
}
