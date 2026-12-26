import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useListQuery } from '../listQuery';

type AccessLogResponse = components['schemas']['AccessLogItem'];

export type AccessLog = AccessLogResponse;

export const ACCESS_LOGS_KEY = ['admin', 'accessLogs'] as const;

export function useAdminAccessLogs(params: QueryValues<'/api/admin/access-logs'>) {
  return useListQuery({
    queryKey: [...ACCESS_LOGS_KEY, params],
    queryFn: ({ signal }) => api('GET', '/api/admin/access-logs', { query: params, signal }),
  });
}
