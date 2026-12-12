import { useQuery } from '@tanstack/react-query';
import { APPLICATION_STATUS, JOB_STATUS } from '../../lib/labels';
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

export function isJobCard(item: JobSummaryResponse): item is JobCard {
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

export function isApplicationStatus(value: unknown): value is ApplicationStatus {
  return typeof value === 'string' && Object.hasOwn(APPLICATION_STATUS, value);
}

function parseMyApplication(ref: JobDetailResponse['myApplication']): MyApplication | null {
  const id = ref?.id;
  const status = ref?.status;
  if (id === undefined && status === undefined) {
    return null;
  }
  if (typeof id !== 'number' || !isApplicationStatus(status)) {
    throw new Error('GET /api/jobs/{id} 응답의 myApplication 형식이 맞지 않습니다.');
  }
  return { id, status };
}

export function parseJobDetail(body: JobDetailResponse): JobDetail {
  const { id, status, firstWorkDate, lastWorkDate, poster } = body;
  const posterId = poster?.id;
  if (
    typeof id !== 'number' ||
    !isJobStatus(status) ||
    typeof firstWorkDate !== 'string' ||
    typeof lastWorkDate !== 'string' ||
    typeof posterId !== 'number'
  ) {
    throw new Error(
      'GET /api/jobs/{id} 응답에 id, status, 작업일, poster.id 중 빠진 값이 있습니다.',
    );
  }
  return {
    ...body,
    id,
    status,
    firstWorkDate,
    lastWorkDate,
    poster: { ...poster, id: posterId },
    myApplication: parseMyApplication(body.myApplication),
  };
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
