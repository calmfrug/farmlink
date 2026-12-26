import { useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';

export type PendingCounts = components['schemas']['PendingCounts'];

export const PENDING_KEY = ['admin', 'pendingCounts'] as const;

export function usePendingCounts(enabled = true) {
  return useQuery({
    queryKey: PENDING_KEY,
    queryFn: ({ signal }) => api('GET', '/api/admin/pending-counts', { signal }),
    enabled,
  });
}
