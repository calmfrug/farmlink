import { useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import type { AdminListParams } from './useAdminMembers';

export type StatsRow = components['schemas']['StatsRow'];

export const STATS_KEY = ['admin', 'stats'] as const;

export function useStats(params: AdminListParams, enabled = true) {
  return useQuery({
    queryKey: [...STATS_KEY, params],
    enabled,
    queryFn: () => api<StatsRow[]>(`/api/admin/stats?${new URLSearchParams(params).toString()}`),
  });
}
