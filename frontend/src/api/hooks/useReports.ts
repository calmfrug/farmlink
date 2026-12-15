import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type ReportItemResponse = components['schemas']['ReportItem'];
type ReportPageResponse = components['schemas']['PageResponseReportItem'];
type ReportCreateRequest = components['schemas']['ReportCreateRequest'];

export type MyReportView = {
  id: number;
  target: { id: number; name: string };
  reasonName: string;
  jobTitle: string | null;
  seekerPostTitle: string | null;
  status: ReportItemResponse['status'];
  createdAt: string;
  adminComment: string | null;
  processedAt: string | null;
};
export type MyReportPage = { content: MyReportView[]; totalElements: number; totalPages: number };
export type MyReportsParams = Readonly<Record<string, string>>;

const MY_REPORTS_KEY: QueryKey = ['reports', 'mine'];

function parseReport(item: ReportItemResponse): MyReportView {
  const { id, target, reasonName, status, createdAt } = item;
  if (
    typeof id !== 'number' ||
    typeof target?.id !== 'number' ||
    typeof target.name !== 'string' ||
    typeof reasonName !== 'string' ||
    typeof status !== 'string' ||
    typeof createdAt !== 'string'
  ) {
    throw new Error('신고 응답에 id, target, reasonName, status, createdAt 중 빠진 값이 있습니다.');
  }
  return {
    id,
    target: { id: target.id, name: target.name },
    reasonName,
    jobTitle: item.jobTitle ?? null,
    seekerPostTitle: item.seekerPostTitle ?? null,
    status,
    createdAt,
    adminComment: item.adminComment ?? null,
    processedAt: item.processedAt ?? null,
  };
}

export function useMyReports(params: MyReportsParams) {
  return useListQuery({
    queryKey: ['reports', 'mine', params],
    queryFn: async (): Promise<MyReportPage> => {
      const body = await api<ReportPageResponse>(
        `/api/reports/mine?${new URLSearchParams(params).toString()}`,
      );
      return {
        content: (body.content ?? []).map(parseReport),
        totalElements: body.totalElements ?? 0,
        totalPages: body.totalPages ?? 0,
      };
    },
  });
}

export function useCreateReport() {
  const result = useActionResult('신고를 접수했어요', 'form');
  return useMutation({
    mutationFn: (body: ReportCreateRequest) =>
      api<unknown>('/api/reports', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      }),
    onSuccess: () => result.succeeded([MY_REPORTS_KEY]),
    onError: (error) => result.failed(error, [MY_REPORTS_KEY]),
  });
}
