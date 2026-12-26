import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { reasonBody, useActionResult } from './useApplications';
import { jobDetailQueryKey } from './useJobs';
import { useListQuery } from '../listQuery';

type ApplicationItemResponse = components['schemas']['ApplicationItem'];
type ApplicantResponse = components['schemas']['ApplicationApplicantSummary'];
type ApplicationPageResponse = components['schemas']['PageResponseApplicationItem'];

export type Applicant = ApplicantResponse;
export type ApplicantItem = ApplicationItemResponse & { applicant: Applicant };
export type ApplicantPage = Omit<ApplicationPageResponse, 'content'> & { content: ApplicantItem[] };
export type RejectApplication = { applicationId: number; reason: string };

function parseApplicant(item: ApplicationItemResponse): ApplicantItem {
  const { applicant } = item;
  if (applicant == null) {
    throw new Error('GET /api/jobs/{id}/applications 응답 항목에 applicant가 없습니다.');
  }
  return { ...item, applicant };
}

async function fetchApplicants(
  jobId: number,
  params: QueryValues<'/api/jobs/{id}/applications'>,
  signal: AbortSignal,
): Promise<ApplicantPage> {
  const body = await api('GET', '/api/jobs/{id}/applications', {
    path: { id: jobId },
    query: params,
    signal,
  });
  return { ...body, content: body.content.map(parseApplicant) };
}

export function useApplicants(jobId: number, params: QueryValues<'/api/jobs/{id}/applications'>) {
  return useListQuery({
    queryKey: ['applications', 'byJob', jobId, params],
    queryFn: ({ signal }) => fetchApplicants(jobId, params, signal),
  });
}

function decisionKeys(jobId: number): readonly QueryKey[] {
  return [['applications'], jobDetailQueryKey(jobId), ['jobs', 'mine']];
}

export function useAccept(jobId: number, hold?: () => Promise<void>) {
  const result = useActionResult('수락했어요');
  const keys = decisionKeys(jobId);
  return useMutation({
    mutationFn: (applicationId: number) =>
      api('POST', '/api/applications/{id}/accept', { path: { id: applicationId } }),
    onSuccess: async () => {
      await hold?.();
      await result.succeeded(keys);
    },
    onError: (error) => result.failed(error, keys),
  });
}

export function useReject(jobId: number) {
  const result = useActionResult('거절했어요', 'form');
  const keys = decisionKeys(jobId);
  return useMutation({
    mutationFn: ({ applicationId, reason }: RejectApplication) =>
      api('POST', '/api/applications/{id}/reject', {
        path: { id: applicationId },
        body: reasonBody(reason),
      }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
