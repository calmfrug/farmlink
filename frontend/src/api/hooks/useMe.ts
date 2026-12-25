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
export type GradeHistoryPage = components['schemas']['PageResponseGradeHistoryItem'];
export type GradeHistoryItem = components['schemas']['GradeHistoryItem'];
export type GradeProgress = components['schemas']['GradeProgress'];
export type GradeHistoryParams = { page: number };

function jsonRequest(
  method: 'PATCH' | 'DELETE',
  body: UpdateMemberRequest | ChangePasswordRequest | WithdrawRequest,
): RequestInit {
  return { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) };
}

export function useUpdateMe() {
  const client = useQueryClient();
  const invalidateMe = () => void client.invalidateQueries({ queryKey: meQueryKey });
  return useMutation({
    mutationFn: (body: UpdateMemberRequest) =>
      api<unknown>('/api/members/me', jsonRequest('PATCH', body)),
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
    mutationFn: (body: ChangePasswordRequest) =>
      api<null>('/api/members/me/password', jsonRequest('PATCH', body)),
    onSuccess: () => client.invalidateQueries({ queryKey: meQueryKey }),
  });
}

export function useWithdraw() {
  const endSession = useEndSession();
  const toast = useToast();
  return useMutation({
    mutationFn: (body: WithdrawRequest) => {
      beginSessionEnd();
      return api<null>('/api/members/me', jsonRequest('DELETE', body));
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
    queryFn: () =>
      api<GradeHistoryPage>(
        `/api/members/me/grade-history?${new URLSearchParams({ page: String(params.page) }).toString()}`,
      ),
  });
}

export function useGradeProgress() {
  return useQuery({
    queryKey: gradeProgressQueryKey,
    queryFn: () => api<GradeProgress>('/api/members/me/grade-progress'),
  });
}
