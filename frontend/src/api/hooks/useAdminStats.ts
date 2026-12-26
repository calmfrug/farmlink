import { useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';

export type StatsRow = components['schemas']['StatsRow'];

export const STATS_KEY = ['admin', 'stats'] as const;

export function useStats(params: QueryValues<'/api/admin/stats'>, enabled = true) {
  return useQuery({
    queryKey: [...STATS_KEY, params],
    enabled,
    queryFn: ({ signal }) => api('GET', '/api/admin/stats', { query: params, signal }),
  });
}
