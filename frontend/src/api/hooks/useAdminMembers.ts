import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api, jsonRequest } from '../client';
import type { components } from '../schema';
import { postReason, useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

export type CreateMemberRequest = components['schemas']['AdminMemberCreateRequest'];
export type UpdateMemberRequest = components['schemas']['AdminMemberUpdateRequest'];
export type AssignGradeRequest = components['schemas']['GradeAssignRequest'];

export type AdminMember = components['schemas']['MemberAdminDetail'];
export type MemberHistory = components['schemas']['MemberHistoryItem'];
export type MemberType = AdminMember['memberType'];
export type MemberStatus = AdminMember['status'];
export type AdminAction = MemberHistory['action'];

export type AdminListParams = Readonly<Record<string, string>>;

const MEMBERS_KEY = ['admin', 'members'] as const;

function memberKey(id: number): QueryKey {
  return ['admin', 'member', id];
}

function historyKey(id: number): QueryKey {
  return ['admin', 'memberHistory', id];
}

export function useAdminMembers(params: AdminListParams) {
  return useListQuery({
    queryKey: [...MEMBERS_KEY, params],
    queryFn: () =>
      api<components['schemas']['PageResponseMemberAdminDetail']>(
        `/api/admin/members?${new URLSearchParams(params).toString()}`,
      ),
  });
}

export function useAdminMember(id: number) {
  return useQuery({
    queryKey: memberKey(id),
    queryFn: () => api<AdminMember>(`/api/admin/members/${id}`),
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });
}

export function useMemberHistory(id: number, params: AdminListParams) {
  return useListQuery({
    queryKey: [...historyKey(id), params],
    queryFn: () =>
      api<components['schemas']['PageResponseMemberHistoryItem']>(
        `/api/admin/members/${id}/history?${new URLSearchParams(params).toString()}`,
      ),
  });
}

export function useCreateMember() {
  const result = useActionResult('회원을 등록했어요', 'form');
  const keys = [MEMBERS_KEY];
  return useMutation({
    mutationFn: (body: CreateMemberRequest) =>
      api<AdminMember>('/api/admin/members', jsonRequest('POST', body)),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

const PROCESSED = '처리했어요';

function changeKeys(id: number): readonly QueryKey[] {
  return [MEMBERS_KEY, memberKey(id), historyKey(id)];
}

function useMemberChange<V>(id: number, send: (variables: V) => Promise<unknown>) {
  const result = useActionResult(PROCESSED, 'form');
  const keys = changeKeys(id);
  return useMutation({
    mutationFn: send,
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

export function useUpdateMember(id: number) {
  return useMemberChange(id, (body: UpdateMemberRequest) =>
    api<unknown>(`/api/admin/members/${id}`, jsonRequest('PATCH', body)),
  );
}

function useStatusChange(id: number, action: 'suspend' | 'resume' | 'withdraw') {
  return useMemberChange(id, (reason: string) =>
    api<unknown>(`/api/admin/members/${id}/${action}`, postReason(reason)),
  );
}

export function useSuspendMember(id: number) {
  return useStatusChange(id, 'suspend');
}

export function useResumeMember(id: number) {
  return useStatusChange(id, 'resume');
}

export function useWithdrawMember(id: number) {
  return useStatusChange(id, 'withdraw');
}

export function useDismissPasswordReset(id: number) {
  return useMemberChange(id, (reason: string) =>
    api<unknown>(
      `/api/admin/members/${id}/password-reset-request`,
      jsonRequest('DELETE', { reason }),
    ),
  );
}

export function useAssignGrade(id: number) {
  return useMemberChange(id, (body: AssignGradeRequest) =>
    api<unknown>(`/api/admin/members/${id}/grade`, jsonRequest('PUT', body)),
  );
}

async function issueTemporaryPassword(id: number, reason: string): Promise<string> {
  const body = await api<components['schemas']['TemporaryPassword']>(
    `/api/admin/members/${id}/reset-password`,
    postReason(reason),
  );
  return body.temporaryPassword;
}

export function useResetPassword(id: number, onIssued: (temporaryPassword: string) => void) {
  const result = useActionResult(null, 'form');
  const keys = changeKeys(id);
  return useMutation({
    mutationFn: async (reason: string): Promise<void> => {
      onIssued(await issueTemporaryPassword(id, reason));
    },
    gcTime: 0,
    onSuccess: () => {
      void result.succeeded(keys);
    },
    onError: (error) => result.failed(error, keys),
  });
}
