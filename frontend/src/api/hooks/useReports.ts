import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api, jsonRequest } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type ReportCreateRequest = components['schemas']['ReportCreateRequest'];

export type MyReportView = components['schemas']['ReportItem'];
export type MyReportPage = components['schemas']['PageResponseReportItem'];
export type MyReportsParams = Readonly<Record<string, string>>;

const MY_REPORTS_KEY: QueryKey = ['reports', 'mine'];

export function useMyReports(params: MyReportsParams) {
  return useListQuery({
    queryKey: ['reports', 'mine', params],
    queryFn: () => api<MyReportPage>(`/api/reports/mine?${new URLSearchParams(params).toString()}`),
  });
}

export function useCreateReport() {
  const result = useActionResult('신고를 접수했어요', 'form');
  return useMutation({
    mutationFn: (body: ReportCreateRequest) =>
      api<unknown>('/api/reports', jsonRequest('POST', body)),
    onSuccess: () => result.succeeded([MY_REPORTS_KEY]),
    onError: (error) => result.failed(error, [MY_REPORTS_KEY]),
  });
}
