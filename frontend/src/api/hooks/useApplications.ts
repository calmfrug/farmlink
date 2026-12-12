import { useMutation, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { useToast } from '../../components/Toast';
import { errorView } from '../../lib/errors';
import { ApiError, api } from '../client';
import { jobDetailQueryKey } from './useJobs';

function refreshesData(error: unknown): boolean {
  return error instanceof ApiError && (error.status === 409 || error.status === 404);
}

function useActionResult(successMessage: string) {
  const client = useQueryClient();
  const toast = useToast();
  const invalidate = async (keys: readonly QueryKey[]): Promise<void> => {
    await Promise.all(keys.map((queryKey) => client.invalidateQueries({ queryKey })));
  };
  return {
    succeeded: (keys: readonly QueryKey[]): Promise<void> => {
      toast.show(successMessage);
      return invalidate(keys);
    },
    failed: async (error: unknown, keys: readonly QueryKey[]): Promise<void> => {
      toast.show(errorView(error, 'action').message, 'error');
      if (refreshesData(error)) {
        await invalidate(keys);
      }
    },
  };
}

export function useApply(jobId: number) {
  const result = useActionResult('지원했습니다.');
  const keys = [jobDetailQueryKey(jobId), ['applications', 'mine']] as const;
  return useMutation({
    mutationFn: () => api<unknown>(`/api/jobs/${jobId}/applications`, { method: 'POST' }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

function cancelKeys(applicationId: number): readonly QueryKey[] {
  return [['applications'], ['jobs'], ['schedules', applicationId], ['settlements']];
}

export function useCancelApplication() {
  const result = useActionResult('지원을 취소했습니다.');
  return useMutation({
    mutationFn: (applicationId: number) =>
      api<unknown>(`/api/applications/${applicationId}/cancel`, { method: 'POST' }),
    onSuccess: (_data, applicationId) => result.succeeded(cancelKeys(applicationId)),
    onError: (error, applicationId) => result.failed(error, cancelKeys(applicationId)),
  });
}
