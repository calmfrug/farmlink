import { useMutation, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { ApiError, api } from '../client';
import type { components } from '../schema';
import { jobDetailQueryKey, parseJobDetail } from './useJobs';

export type JobCreateRequest = components['schemas']['JobCreateRequest'];
export type JobUpdateRequest = components['schemas']['JobUpdateRequest'];
type JobDetailResponse = components['schemas']['JobDetail'];

const MINE_KEY = ['jobs', 'mine'] as const;

function jobChangeKeys(id: number): readonly QueryKey[] {
  return [jobDetailQueryKey(id), MINE_KEY, ['jobs', 'search']];
}

function jsonRequest(method: 'POST' | 'PATCH', body: JobCreateRequest | JobUpdateRequest) {
  return { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) };
}

function refreshesData(error: unknown): boolean {
  return error instanceof ApiError && (error.status === 409 || error.status === 404);
}

function useInvalidate() {
  const client = useQueryClient();
  return async (keys: readonly QueryKey[]): Promise<void> => {
    await Promise.all(keys.map((queryKey) => client.invalidateQueries({ queryKey })));
  };
}

function useJobChange<V>(keys: readonly QueryKey[], send: (variables: V) => Promise<unknown>) {
  const invalidate = useInvalidate();
  return useMutation({
    mutationFn: send,
    onSuccess: () => invalidate(keys),
    onError: async (error) => {
      if (refreshesData(error)) {
        await invalidate(keys);
      }
    },
  });
}

export function uploadJobFile(jobId: number, file: File): Promise<unknown> {
  const body = new FormData();
  body.append('file', file);
  return api<unknown>(`/api/jobs/${jobId}/files`, { method: 'POST', body });
}

export function useCreateJob() {
  const invalidate = useInvalidate();
  return useMutation({
    mutationFn: async (body: JobCreateRequest) =>
      parseJobDetail(await api<JobDetailResponse>('/api/jobs', jsonRequest('POST', body))),
    onSuccess: () => void invalidate([MINE_KEY]),
    onError: (error) => {
      if (refreshesData(error)) {
        void invalidate([MINE_KEY]);
      }
    },
  });
}

export function useUpdateJob(id: number) {
  const invalidate = useInvalidate();
  const keys = jobChangeKeys(id);
  return useMutation({
    mutationFn: (body: JobUpdateRequest) =>
      api<unknown>(`/api/jobs/${id}`, jsonRequest('PATCH', body)),
    onSuccess: () => void invalidate(keys),
    onError: async (error) => {
      if (refreshesData(error)) {
        await invalidate(keys);
      }
    },
  });
}

export function useUploadJobFile(id: number) {
  return useJobChange(jobChangeKeys(id), (file: File) => uploadJobFile(id, file));
}

export function useDeleteJobFile(id: number) {
  return useJobChange(jobChangeKeys(id), (fileId: number) =>
    api<unknown>(`/api/jobs/${id}/files/${fileId}`, { method: 'DELETE' }),
  );
}
