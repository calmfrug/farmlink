import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';
import { PENDING_KEY } from './useAdminPending';

export type CreateMemberRequest = components['schemas']['AdminMemberCreateRequest'];
export type UpdateMemberRequest = components['schemas']['AdminMemberUpdateRequest'];
export type AssignGradeRequest = components['schemas']['GradeAssignRequest'];

export type AdminMember = components['schemas']['MemberAdminDetail'];
export type MemberHistory = components['schemas']['MemberHistoryItem'];
export type MemberType = AdminMember['memberType'];
export type MemberStatus = AdminMember['status'];
export type AdminAction = MemberHistory['action'];

const MEMBERS_KEY = ['admin', 'members'] as const;

function memberKey(id: number): QueryKey {
  return ['admin', 'member', id];
}

function historyKey(id: number): QueryKey {
  return ['admin', 'memberHistory', id];
}

export function useAdminMembers(params: QueryValues<'/api/admin/members'>) {
  return useListQuery({
    queryKey: [...MEMBERS_KEY, params],
    queryFn: ({ signal }) => api('GET', '/api/admin/members', { query: params, signal }),
  });
}

export function useAdminMember(id: number) {
  return useQuery({
    queryKey: memberKey(id),
    queryFn: ({ signal }) => api('GET', '/api/admin/members/{id}', { path: { id }, signal }),
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });
}

export function useMemberHistory(
  id: number,
  params: QueryValues<'/api/admin/members/{id}/history'>,
) {
  return useListQuery({
    queryKey: [...historyKey(id), params],
    queryFn: ({ signal }) =>
      api('GET', '/api/admin/members/{id}/history', { path: { id }, query: params, signal }),
  });
}

export function useCreateMember() {
  const result = useActionResult('회원을 등록했어요', 'form');
  const keys = [MEMBERS_KEY];
  return useMutation({
    mutationFn: (body: CreateMemberRequest) => api('POST', '/api/admin/members', { body }),
    onSuccess: () => result.succeeded(keys),
    onError: (error) => result.failed(error, keys),
  });
}

const PROCESSED = '처리했어요';

function changeKeys(id: number): readonly QueryKey[] {
  return [MEMBERS_KEY, memberKey(id), historyKey(id), PENDING_KEY];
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
    api('PATCH', '/api/admin/members/{id}', { path: { id }, body }),
  );
}

function useStatusChange(id: number, action: 'suspend' | 'resume' | 'withdraw') {
  return useMemberChange(id, (reason: string) =>
    api('POST', `/api/admin/members/{id}/${action}`, { path: { id }, body: { reason } }),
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
    api('DELETE', '/api/admin/members/{id}/password-reset-request', {
      path: { id },
      body: { reason },
    }),
  );
}

export function useAssignGrade(id: number) {
  return useMemberChange(id, (body: AssignGradeRequest) =>
    api('PUT', '/api/admin/members/{id}/grade', { path: { id }, body }),
  );
}

async function issueTemporaryPassword(id: number, reason: string): Promise<string> {
  const body = await api('POST', '/api/admin/members/{id}/reset-password', {
    path: { id },
    body: { reason },
  });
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
