import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { postReason, useActionResult } from './useApplications';
import { isApplicationStatus, jobDetailQueryKey, type ApplicationStatus } from './useJobs';

type ApplicationItemResponse = components['schemas']['ApplicationItem'];
type ApplicantResponse = components['schemas']['ApplicationApplicantSummary'];
type ApplicationPageResponse = components['schemas']['PageResponseApplicationItem'];

export type Applicant = ApplicantResponse & { id: number; name: string };
export type ApplicantItem = Omit<ApplicationItemResponse, 'id' | 'status' | 'applicant'> & {
  id: number;
  status: ApplicationStatus;
  applicant: Applicant;
};
export type ApplicantPage = { content: ApplicantItem[]; totalElements: number; totalPages: number };
export type ApplicantsParams = Readonly<Record<string, string>>;
export type RejectApplication = { applicationId: number; reason: string };

function parseApplicant(item: ApplicationItemResponse): ApplicantItem {
  const { id, status, applicant } = item;
  const applicantId = applicant?.id;
  const name = applicant?.name;
  if (
    typeof id !== 'number' ||
    !isApplicationStatus(status) ||
    typeof applicantId !== 'number' ||
    typeof name !== 'string'
  ) {
    throw new Error(
      'GET /api/jobs/{id}/applications 응답 항목에 id, status, applicant.id, applicant.name 중 빠진 값이 있습니다.',
    );
  }
  return { ...item, id, status, applicant: { ...applicant, id: applicantId, name } };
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
  return useQuery({
    queryKey: ['applications', 'byJob', jobId, params],
    queryFn: () => fetchApplicants(jobId, params),
  });
}

function decisionKeys(jobId: number): readonly QueryKey[] {
  return [['applications'], jobDetailQueryKey(jobId), ['jobs', 'mine']];
}

export function useAccept(jobId: number) {
  const result = useActionResult('수락했습니다.');
  const keys = decisionKeys(jobId);
  return useMutation({
    mutationFn: (applicationId: number) =>
      api<unknown>(`/api/applications/${applicationId}/accept`, { method: 'POST' }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useReject(jobId: number) {
  const result = useActionResult('거절했습니다.', 'form');
  const keys = decisionKeys(jobId);
  return useMutation({
    mutationFn: ({ applicationId, reason }: RejectApplication) =>
      api<unknown>(`/api/applications/${applicationId}/reject`, postReason(reason)),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}
