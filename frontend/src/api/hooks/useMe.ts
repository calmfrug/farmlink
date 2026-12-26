import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useToast } from '../../components/Toast';
import { isStaleOrUnknown as refreshesData } from '../apiError';
import { api, beginSessionEnd, finishSessionEnd, redirectIfUnauthorized } from '../client';
import { gradeProgressQueryKey, meQueryKey } from '../queryClient';
import type { components } from '../schema';
import { useEndSession } from './useAuthMutations';
import { useListQuery } from '../listQuery';

export type UpdateMemberRequest = components['schemas']['UpdateMemberRequest'];
export type ChangePasswordRequest = components['schemas']['ChangePasswordRequest'];
export type WithdrawRequest = components['schemas']['WithdrawRequest'];
export type GradeHistoryItem = components['schemas']['GradeHistoryItem'];
export type GradeProgress = components['schemas']['GradeProgress'];
export type GradeHistoryParams = { page: number };

export function useUpdateMe() {
  const client = useQueryClient();
  const invalidateMe = () => void client.invalidateQueries({ queryKey: meQueryKey });
  return useMutation({
    mutationFn: (body: UpdateMemberRequest) => api('PATCH', '/api/members/me', { body }),
    onSuccess: invalidateMe,
    onError: (error) => {
      if (refreshesData(error)) {
        invalidateMe();
      }
    },
  });
}

export function useChangePassword() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (body: ChangePasswordRequest) => api('PATCH', '/api/members/me/password', { body }),
    onSuccess: () => client.invalidateQueries({ queryKey: meQueryKey }),
  });
}

export function useWithdraw() {
  const endSession = useEndSession();
  const toast = useToast();
  return useMutation({
    mutationFn: (body: WithdrawRequest) => {
      beginSessionEnd();
      return api('DELETE', '/api/members/me', { body });
    },
    onSuccess: async () => {
      await endSession();
      toast.show('탈퇴했어요');
    },
    onError: redirectIfUnauthorized,
    onSettled: finishSessionEnd,
  });
}

export function useGradeHistory(params: GradeHistoryParams) {
  return useListQuery({
    queryKey: ['gradeHistory', params],
    queryFn: ({ signal }) =>
      api('GET', '/api/members/me/grade-history', { query: { page: String(params.page) }, signal }),
  });
}

export function useGradeProgress() {
  return useQuery({
    queryKey: gradeProgressQueryKey,
    queryFn: ({ signal }) => api('GET', '/api/members/me/grade-progress', { signal }),
  });
}
