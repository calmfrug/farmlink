import { useQuery } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useCursorQuery, withCursor } from '../cursorQuery';
import { refetchesOnFocus } from '../listQuery';

type JobDetailResponse = components['schemas']['JobDetail'];
type JobSummaryResponse = components['schemas']['JobSummary'];
type JobPageResponse = components['schemas']['CountedCursorPageJobSummary'];

export type JobStatus = JobSummaryResponse['status'];
export type ApplicationStatus = NonNullable<components['schemas']['ApplicationItem']['status']>;
export type MyApplication = components['schemas']['MyApplicationRef'];

export type JobDetail = Omit<JobDetailResponse, 'myApplication'> & {
  myApplication: MyApplication | null;
};

export type JobCard = JobSummaryResponse;
export type JobPage = { content: JobCard[]; totalElements: number; totalPages: number };
export type JobSearchPage = {
  content: JobCard[];
  nextCursor: string | null;
  totalElements: number | null;
  totalCapped: boolean;
};
export type JobSearchParams = Readonly<Record<string, string>>;

async function fetchJobSearch(
  params: JobSearchParams,
  cursor: string | null,
): Promise<JobSearchPage> {
  const body = await api<JobPageResponse>(`/api/jobs?${withCursor(params, cursor)}`);
  return {
    content: body.content ?? [],
    nextCursor: body.nextCursor ?? null,
    totalElements: body.totalElements ?? null,
    totalCapped: body.totalCapped ?? false,
  };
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

export function parseJobDetail(body: JobDetailResponse): JobDetail {
  return { ...body, myApplication: body.myApplication ?? null };
}

export function jobDetailQueryKey(id: number) {
  return ['jobs', 'detail', id] as const;
}

export function useJobDetail(id: number) {
  return useQuery({
    queryKey: jobDetailQueryKey(id),
    queryFn: async () => parseJobDetail(await api<JobDetailResponse>(`/api/jobs/${id}`)),
  });
}
