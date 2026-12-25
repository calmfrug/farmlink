import { useMutation, useQuery, type QueryKey } from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { postReason, useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type MemberResponse = components['schemas']['MemberAdminDetail'];
type MemberPageResponse = components['schemas']['PageResponseMemberAdminDetail'];
type HistoryResponse = components['schemas']['MemberHistoryItem'];
type HistoryPageResponse = components['schemas']['PageResponseMemberHistoryItem'];

export type CreateMemberRequest = components['schemas']['AdminMemberCreateRequest'];
export type UpdateMemberRequest = components['schemas']['AdminMemberUpdateRequest'];
export type AssignGradeRequest = components['schemas']['GradeAssignRequest'];

export type MemberType = NonNullable<MemberResponse['memberType']>;
export type MemberStatus = NonNullable<MemberResponse['status']>;
export type AdminAction = NonNullable<HistoryResponse['action']>;

export type AdminMember = Omit<MemberResponse, 'id' | 'memberType' | 'status'> & {
  id: number;
  memberType: MemberType;
  status: MemberStatus;
};
export type MemberHistory = Omit<HistoryResponse, 'id' | 'action'> & {
  id: number;
  action: AdminAction;
};
export type Page<T> = { content: T[]; totalElements: number; totalPages: number };
export type AdminListParams = Readonly<Record<string, string>>;

const MEMBERS_KEY = ['admin', 'members'] as const;

function memberKey(id: number): QueryKey {
  return ['admin', 'member', id];
}

function historyKey(id: number): QueryKey {
  return ['admin', 'memberHistory', id];
}

function parseMember(item: MemberResponse, source: string): AdminMember {
  const { id, memberType, status } = item;
  if (typeof id !== 'number' || memberType === undefined || status === undefined) {
    throw new Error(`${source} 응답에 id, memberType, status 중 빠진 값이 있습니다.`);
  }
  return { ...item, id, memberType, status };
}

function parseHistory(item: HistoryResponse): MemberHistory {
  const { id, action } = item;
  if (typeof id !== 'number' || action === undefined) {
    throw new Error(
      'GET /api/admin/members/{id}/history 응답 항목에 id, action 중 빠진 값이 있습니다.',
    );
  }
  return { ...item, id, action };
}

export function pageOf<R, T>(
  body: { content?: R[]; totalElements?: number; totalPages?: number },
  parse: (item: R) => T,
): Page<T> {
  return {
    content: (body.content ?? []).map(parse),
    totalElements: body.totalElements ?? 0,
    totalPages: body.totalPages ?? 0,
  };
}

function jsonRequest(
  method: 'POST' | 'PATCH' | 'PUT',
  body: CreateMemberRequest | UpdateMemberRequest | AssignGradeRequest,
): RequestInit {
  return { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) };
}

export function useAdminMembers(params: AdminListParams) {
  return useListQuery({
    queryKey: [...MEMBERS_KEY, params],
    queryFn: async () => {
      const body = await api<MemberPageResponse>(
        `/api/admin/members?${new URLSearchParams(params).toString()}`,
      );
      return pageOf(body, (item) => parseMember(item, 'GET /api/admin/members'));
    },
  });
}

export function useAdminMember(id: number) {
  return useQuery({
    queryKey: memberKey(id),
    queryFn: async () =>
      parseMember(
        await api<MemberResponse>(`/api/admin/members/${id}`),
        'GET /api/admin/members/{id}',
      ),
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });
}

export function useMemberHistory(id: number, params: AdminListParams) {
  return useListQuery({
    queryKey: [...historyKey(id), params],
    queryFn: async () => {
      const body = await api<HistoryPageResponse>(
        `/api/admin/members/${id}/history?${new URLSearchParams(params).toString()}`,
      );
      return pageOf(body, parseHistory);
    },
  });
}

export function useCreateMember() {
  const result = useActionResult('회원을 등록했어요', 'form');
  const keys = [MEMBERS_KEY];
  return useMutation({
    mutationFn: async (body: CreateMemberRequest) =>
      parseMember(
        await api<MemberResponse>('/api/admin/members', jsonRequest('POST', body)),
        'POST /api/admin/members',
      ),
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
    api<unknown>(`/api/admin/members/${id}/password-reset-request`, {
      method: 'DELETE',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ reason }),
    }),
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
  if (typeof body.temporaryPassword !== 'string' || body.temporaryPassword === '') {
    throw new Error(
      'POST /api/admin/members/{id}/reset-password 응답에 temporaryPassword가 없습니다.',
    );
  }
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
