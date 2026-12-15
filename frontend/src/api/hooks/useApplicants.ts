import { useMutation, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { postReason, useActionResult } from './useApplications';
import { jobDetailQueryKey } from './useJobs';
import { useListQuery } from '../listQuery';

type ApplicationItemResponse = components['schemas']['ApplicationItem'];
type ApplicantResponse = components['schemas']['ApplicationApplicantSummary'];
type ApplicationPageResponse = components['schemas']['PageResponseApplicationItem'];

export type Applicant = ApplicantResponse;
export type ApplicantItem = ApplicationItemResponse & { applicant: Applicant };
export type ApplicantPage = { content: ApplicantItem[]; totalElements: number; totalPages: number };
export type ApplicantsParams = Readonly<Record<string, string>>;
export type RejectApplication = { applicationId: number; reason: string };

function parseApplicant(item: ApplicationItemResponse): ApplicantItem {
  const { applicant } = item;
  if (applicant == null) {
    throw new Error('GET /api/jobs/{id}/applications 응답 항목에 applicant가 없습니다.');
  }
  return { ...item, applicant };
}

async function fetchApplicants(jobId: number, params: ApplicantsParams): Promise<ApplicantPage> {
  const body = await api<ApplicationPageResponse>(
    `/api/jobs/${jobId}/applications?${new URLSearchParams(params).toString()}`,
  );
  return {
    content: (body.content ?? []).map(parseApplicant),
    totalElements: body.totalElements ?? 0,
    totalPages: body.totalPages ?? 0,
  };
}

export function useApplicants(jobId: number, params: ApplicantsParams) {
  return useListQuery({
    queryKey: ['applications', 'byJob', jobId, params],
    queryFn: () => fetchApplicants(jobId, params),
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
      api<unknown>(`/api/applications/${applicationId}/accept`, { method: 'POST' }),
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
      api<unknown>(`/api/applications/${applicationId}/reject`, postReason(reason)),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
