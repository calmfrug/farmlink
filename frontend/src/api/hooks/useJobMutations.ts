import { useMutation, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { isStaleOrUnknown as refreshesData } from '../apiError';
import { shrinkPhoto } from '../../lib/shrinkPhoto';
import { api } from '../client';
import type { components } from '../schema';
import { jobDetailQueryKey } from './useJobs';

export type JobCreateRequest = components['schemas']['JobCreateRequest'];
export type JobUpdateRequest = components['schemas']['JobUpdateRequest'];

const MINE_KEY = ['jobs', 'mine'] as const;

function jobChangeKeys(id: number): readonly QueryKey[] {
  return [jobDetailQueryKey(id), MINE_KEY, ['jobs', 'search']];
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

async function uploadJobFile(jobId: number, file: File): Promise<unknown> {
  const body = new FormData();
  body.append('file', await shrinkPhoto(file));
  return api('POST', '/api/jobs/{id}/files', { path: { id: jobId }, body });
}

export function useUploadNewJobPhotos() {
  const client = useQueryClient();
  const invalidate = useInvalidate();
  return async (jobId: number, files: readonly File[]): Promise<number> => {
    let failed = 0;
    for (const file of files) {
      try {
        await uploadJobFile(jobId, file);
      } catch {
        failed += 1;
      }
    }
    if (files.length > 0) {
      const keys = jobChangeKeys(jobId);
      await Promise.all(keys.map((queryKey) => client.cancelQueries({ queryKey })));
      void invalidate(keys);
    }
    return failed;
  };
}

export function useCreateJob() {
  const invalidate = useInvalidate();
  return useMutation({
    mutationFn: ({ body, requestKey }: { body: JobCreateRequest; requestKey: string }) =>
      api('POST', '/api/jobs', { body, headers: { 'Idempotency-Key': requestKey } }),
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
    mutationFn: (body: JobUpdateRequest) => api('PATCH', '/api/jobs/{id}', { path: { id }, body }),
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
    api('DELETE', '/api/jobs/{id}/files/{fileId}', { path: { id, fileId } }),
  );
}
