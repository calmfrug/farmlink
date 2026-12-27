import { useMutation, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { useToast } from '../../components/Toast';
import { errorView, showsInForm, type ErrorTrigger } from '../../lib/errors';
import { isStaleOrUnknown } from '../apiError';
import { ApiError, api, type ErrorCode } from '../client';
import { jobDetailQueryKey } from './useJobs';

function refreshesData(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    (isStaleOrUnknown(error) ||
      error.fieldErrors.some((fieldError) => fieldError.field === 'workDates'))
  );
}

type ActionTrigger = Exclude<ErrorTrigger, 'query'>;

export function useActionResult(
  successMessage: string | null,
  trigger: ActionTrigger = 'action',
  messages: Readonly<Partial<Record<ErrorCode, string>>> = {},
  serverMessageCodes: readonly ErrorCode[] = [],
) {
  const client = useQueryClient();
  const toast = useToast();
  const invalidate = async (keys: readonly QueryKey[]): Promise<void> => {
    await Promise.all(keys.map((queryKey) => client.invalidateQueries({ queryKey })));
  };
  return {
    succeeded: (keys: readonly QueryKey[]): Promise<void> => {
      if (successMessage !== null) {
        toast.show(successMessage);
      }
      return invalidate(keys);
    },
    failed: async (error: unknown, keys: readonly QueryKey[]): Promise<void> => {
      if (!(trigger === 'form' && showsInForm(error))) {
        const fromServer =
          error instanceof ApiError &&
          error.code !== null &&
          serverMessageCodes.includes(error.code) &&
          error.message !== ''
            ? error.message
            : undefined;
        const override =
          fromServer ??
          (error instanceof ApiError && error.code !== null ? messages[error.code] : undefined);
        toast.show(override ?? errorView(error, 'action').message, 'error');
      }
      if (refreshesData(error)) {
        await invalidate(keys);
      }
    },
  };
}

export function useApply(jobId: number, hold?: () => Promise<void>) {
  const result = useActionResult('지원했어요', 'form', {
    DAILY_LIMIT: '이 공고에는 오늘 더 지원할 수 없어요. 내일 다시 지원해 주세요.',
  });
  const keys = [jobDetailQueryKey(jobId), ['applications', 'mine']] as const;
  return useMutation({
    mutationFn: (workDates: readonly string[]) =>
      api('POST', '/api/jobs/{id}/applications', {
        path: { id: jobId },
        body: { workDates: [...workDates] },
      }),
    onSuccess: async () => {
      await hold?.();
      await result.succeeded(keys);
    },
    onError: (error) => result.failed(error, keys),
  });
}

function cancelKeys(applicationId: number): readonly QueryKey[] {
  return [['applications'], ['jobs'], ['schedules', applicationId], ['settlements']];
}

export type CancelApplication = { applicationId: number; reason?: string };

export function reasonBody(reason: string | undefined): { reason: string } | undefined {
  return reason === undefined || reason === '' ? undefined : { reason };
}

export function isAwaitingPoster(error: unknown): boolean {
  return error instanceof ApiError && error.code === 'ATTENDANCE_AWAITING_POSTER';
}

export function useCancelApplication(
  trigger: ActionTrigger = 'action',
  showsInModal: (error: unknown) => boolean = () => false,
) {
  const result = useActionResult('지원을 취소했어요', trigger);
  return useMutation({
    mutationFn: ({ applicationId, reason }: CancelApplication) =>
      api('POST', '/api/applications/{id}/cancel', {
        path: { id: applicationId },
        body: reasonBody(reason),
      }),
    onSuccess: (_data, { applicationId }) => result.succeeded(cancelKeys(applicationId)),
    onError: (error, { applicationId }) =>
      showsInModal(error) ? undefined : result.failed(error, cancelKeys(applicationId)),
  });
}

export function useCancelRemaining() {
  const result = useActionResult('남은 날을 취소했어요', 'action', {
    INVALID_STATE:
      '취소할 남은 날이 없거나 구인자가 지난 근무를 이미 처리했어요. 화면을 새로 불러왔어요.',
  });
  return useMutation({
    mutationFn: (applicationId: number) =>
      api('POST', '/api/applications/{id}/cancel-remaining', { path: { id: applicationId } }),
    onSuccess: (_data, applicationId) => result.succeeded(cancelKeys(applicationId)),
    onError: (error, applicationId) => result.failed(error, cancelKeys(applicationId)),
  });
}
