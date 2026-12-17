import { api } from '../client';
import type { components } from '../schema';
import { pageOf, type AdminListParams } from './useAdminMembers';
import { useListQuery } from '../listQuery';

type AccessLogResponse = components['schemas']['AccessLogItem'];
type AccessLogPageResponse = components['schemas']['PageResponseAccessLogItem'];

export type AccessLog = AccessLogResponse;

export const ACCESS_LOGS_KEY = ['admin', 'accessLogs'] as const;

export function useAdminAccessLogs(params: AdminListParams) {
  return useListQuery({
    queryKey: [...ACCESS_LOGS_KEY, params],
    queryFn: async () => {
      const body = await api<AccessLogPageResponse>(
        `/api/admin/access-logs?${new URLSearchParams(params).toString()}`,
      );
      return pageOf(body, (item) => item);
    },
  });
}
