import { useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useCursorQuery, withCursor } from '../cursorQuery';
import { refetchesOnFocus } from '../listQuery';

export type JobStatus = JobCard['status'];
export type ApplicationStatus = components['schemas']['ApplicationItem']['status'];
export type MyApplication = components['schemas']['MyApplicationRef'];

export type JobDetail = components['schemas']['JobDetail'];
export type JobCard = components['schemas']['JobSummary'];
export type JobPage = components['schemas']['PageResponseJobSummary'];
export type JobSearchPage = components['schemas']['CountedCursorPageJobSummary'];
export type JobSearchParams = Readonly<Record<string, string>>;

function fetchJobSearch(params: JobSearchParams, cursor: string | null) {
  return api<JobSearchPage>(`/api/jobs?${withCursor(params, cursor)}`);
}

export function useJobSearch(params: JobSearchParams, enabled: boolean) {
  return useCursorQuery({
    queryKey: ['jobs', 'search', params],
    fetchPage: (cursor) => fetchJobSearch(params, cursor),
    enabled,
  });
}

export function useFirstJobs(params: JobSearchParams) {
  return useQuery({
    queryKey: ['jobs', 'search', 'first', params],
    queryFn: () => fetchJobSearch(params, null),
    refetchOnWindowFocus: refetchesOnFocus,
  });
}

export function jobDetailQueryKey(id: number) {
  return ['jobs', 'detail', id] as const;
}

export function useJobDetail(id: number) {
  return useQuery({
    queryKey: jobDetailQueryKey(id),
    queryFn: () => api<JobDetail>(`/api/jobs/${id}`),
  });
}
