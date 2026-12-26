import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type ReportCreateRequest = components['schemas']['ReportCreateRequest'];

export type MyReportView = components['schemas']['ReportItem'];

const MY_REPORTS_KEY: QueryKey = ['reports', 'mine'];

export function useMyReports(params: QueryValues<'/api/reports/mine'>) {
  return useListQuery({
    queryKey: ['reports', 'mine', params],
    queryFn: ({ signal }) => api('GET', '/api/reports/mine', { query: params, signal }),
  });
}

export function useCreateReport() {
  const result = useActionResult('신고를 접수했어요', 'form');
  return useMutation({
    mutationFn: (body: ReportCreateRequest) => api('POST', '/api/reports', { body }),
    onSuccess: () => result.succeeded([MY_REPORTS_KEY]),
    onError: (error) => result.failed(error, [MY_REPORTS_KEY]),
  });
}
