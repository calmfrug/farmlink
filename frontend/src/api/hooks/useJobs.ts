import { useQuery } from '@tanstack/react-query';
import { JOB_STATUS } from '../../lib/labels';
import { api } from '../client';
import type { components } from '../schema';

type JobDetailResponse = components['schemas']['JobDetail'];
type JobSummaryResponse = components['schemas']['JobSummary'];
type JobPageResponse = components['schemas']['PageResponseJobSummary'];
type PosterResponse = components['schemas']['JobPosterSummary'];

export type JobStatus = NonNullable<JobSummaryResponse['status']>;
export type ApplicationStatus = NonNullable<components['schemas']['ApplicationItem']['status']>;
export type MyApplication = { id: number; status: ApplicationStatus };

export type JobDetail = Omit<
  JobDetailResponse,
  'id' | 'status' | 'firstWorkDate' | 'lastWorkDate' | 'poster' | 'myApplication'
> & {
  id: number;
  status: JobStatus;
  firstWorkDate: string;
  lastWorkDate: string;
  poster: PosterResponse & { id: number };
  myApplication: MyApplication | null;
};

export type JobCard = JobSummaryResponse & { id: number; status: JobStatus };
export type JobSearchResult = { content: JobCard[]; totalElements: number; totalPages: number };
export type JobSearchParams = Readonly<Record<string, string>>;

function isJobStatus(value: unknown): value is JobStatus {
  return typeof value === 'string' && Object.hasOwn(JOB_STATUS, value);
}

function isJobCard(item: JobSummaryResponse): item is JobCard {
  return typeof item.id === 'number' && isJobStatus(item.status);
}

async function fetchJobSearch(params: JobSearchParams): Promise<JobSearchResult> {
  const body = await api<JobPageResponse>(`/api/jobs?${new URLSearchParams(params).toString()}`);
  const content = body.content ?? [];
  if (!content.every(isJobCard)) {
    throw new Error('GET /api/jobs 응답 항목에 id나 status가 없습니다.');
  }
  return { content, totalElements: body.totalElements ?? 0, totalPages: body.totalPages ?? 0 };
}

export function useJobSearch(params: JobSearchParams) {
  return useQuery({
    queryKey: ['jobs', 'search', params],
    queryFn: () => fetchJobSearch(params),
  });
}
