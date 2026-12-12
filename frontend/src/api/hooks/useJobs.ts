import { useQuery } from '@tanstack/react-query';
import { APPLICATION_STATUS } from '../../lib/labels';
import { api } from '../client';
import type { components } from '../schema';

type JobDetailResponse = components['schemas']['JobDetail'];
type JobSummaryResponse = components['schemas']['JobSummary'];
type JobPageResponse = components['schemas']['PageResponseJobSummary'];

export type JobStatus = JobSummaryResponse['status'];
export type ApplicationStatus = NonNullable<components['schemas']['ApplicationItem']['status']>;
export type MyApplication = components['schemas']['MyApplicationRef'];

export type JobDetail = Omit<JobDetailResponse, 'myApplication'> & {
  myApplication: MyApplication | null;
};

export type JobCard = JobSummaryResponse;
export type JobSearchResult = { content: JobCard[]; totalElements: number; totalPages: number };
export type JobSearchParams = Readonly<Record<string, string>>;

async function fetchJobSearch(params: JobSearchParams): Promise<JobSearchResult> {
  const body = await api<JobPageResponse>(`/api/jobs?${new URLSearchParams(params).toString()}`);
  return {
    content: body.content ?? [],
    totalElements: body.totalElements ?? 0,
    totalPages: body.totalPages ?? 0,
  };
}

export function useJobSearch(params: JobSearchParams) {
  return useQuery({
    queryKey: ['jobs', 'search', params],
    queryFn: () => fetchJobSearch(params),
  });
}

export function isApplicationStatus(value: unknown): value is ApplicationStatus {
  return typeof value === 'string' && Object.hasOwn(APPLICATION_STATUS, value);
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
