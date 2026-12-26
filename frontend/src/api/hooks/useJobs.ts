import { useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useCursorQuery, withCursor } from '../cursorQuery';
import { refetchesWhenOld, useListQuery } from '../listQuery';

export type JobStatus = JobCard['status'];
export type ApplicationStatus = components['schemas']['ApplicationItem']['status'];
export type MyApplication = components['schemas']['MyApplicationRef'];

export type JobDetail = components['schemas']['JobDetail'];
export type JobCard = components['schemas']['JobSummary'];
export type JobSearchPage = components['schemas']['CountedCursorPageJobSummary'];

function fetchJobSearch(
  params: QueryValues<'/api/jobs'>,
  cursor: string | null,
  signal: AbortSignal,
) {
  return api('GET', '/api/jobs', { query: withCursor(params, cursor), signal });
}

export function useJobSearch(params: QueryValues<'/api/jobs'>, enabled: boolean) {
  return useCursorQuery({
    queryKey: ['jobs', 'search', params],
    fetchPage: (cursor, signal) => fetchJobSearch(params, cursor, signal),
    enabled,
  });
}

export function useJobDateCounts(
  params: Omit<QueryValues<'/api/jobs/date-counts'>, 'from' | 'to'>,
  range: { from: string; to: string } | null,
) {
  return useListQuery({
    queryKey: ['jobs', 'search', 'dateCounts', { ...params, ...range }],
    queryFn: ({ signal }) =>
      api('GET', '/api/jobs/date-counts', {
        query: { ...params, from: range?.from ?? '', to: range?.to ?? '' },
        signal,
      }),
    enabled: range !== null,
  });
}

export function useFirstJobs(params: QueryValues<'/api/jobs'>) {
  return useQuery({
    queryKey: ['jobs', 'search', 'first', params],
    queryFn: ({ signal }) => fetchJobSearch(params, null, signal),
    refetchOnWindowFocus: refetchesWhenOld,
  });
}

export function jobDetailQueryKey(id: number) {
  return ['jobs', 'detail', id] as const;
}

export function useJobDetail(id: number) {
  return useQuery({
    queryKey: jobDetailQueryKey(id),
    queryFn: ({ signal }) => api('GET', '/api/jobs/{id}', { path: { id }, signal }),
  });
}
