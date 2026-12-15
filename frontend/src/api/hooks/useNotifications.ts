import {
  useMutation,
  useQuery,
  useQueryClient,
  type MutationKey,
  type QueryClient,
  type QueryKey,
} from '@tanstack/react-query';
import { useToast } from '../../components/Toast';
import { ApiError, api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

type NotificationItemResponse = components['schemas']['NotificationItem'];
type NotificationPageResponse = components['schemas']['PageResponseNotificationItem'];
type UnreadCountResponse = components['schemas']['UnreadCount'];

export type NotificationView = {
  id: number;
  type: string;
  message: string;
  jobPostId: number | null;
  read: boolean;
  createdAt: string;
};
export type NotificationPage = {
  content: NotificationView[];
  totalElements: number;
  totalPages: number;
};
export type NotificationsParams = Readonly<Record<string, string>>;

const NOTIFICATIONS_KEY: QueryKey = ['notifications'];
export const markReadMutationKey: MutationKey = ['notifications', 'markRead'];
export const unreadCountQueryKey: QueryKey = ['notifications', 'unreadCount'];

function parseNotification(item: NotificationItemResponse): NotificationView {
  const { id, type, message, jobPostId, read, createdAt } = item;
  if (
    typeof id !== 'number' ||
    typeof type !== 'string' ||
    typeof message !== 'string' ||
    (jobPostId !== null && typeof jobPostId !== 'number') ||
    typeof read !== 'boolean' ||
    typeof createdAt !== 'string'
  ) {
    throw new Error(
      '알림 응답에 id, type, message, jobPostId, read, createdAt 중 빠진 값이 있습니다.',
    );
  }
  return { id, type, message, jobPostId, read, createdAt };
}

export function useNotifications(params: NotificationsParams) {
  return useListQuery({
    queryKey: ['notifications', 'list', params],
    queryFn: async (): Promise<NotificationPage> => {
      const body = await api<NotificationPageResponse>(
        `/api/notifications?${new URLSearchParams(params).toString()}`,
      );
      return {
        content: (body.content ?? []).map(parseNotification),
        totalElements: body.totalElements ?? 0,
        totalPages: body.totalPages ?? 0,
      };
    },
  });
}

export function useUnreadCount() {
  return useQuery({
    queryKey: unreadCountQueryKey,
    queryFn: async (): Promise<number> => {
      const { count } = await api<UnreadCountResponse>('/api/notifications/unread-count');
      if (typeof count !== 'number') {
        throw new Error('안 읽은 알림 응답에 count가 없습니다.');
      }
      return count;
    },
  });
}

type Snapshot = readonly (readonly [QueryKey, unknown])[];

function isNotificationPage(data: unknown): data is NotificationPage {
  return typeof data === 'object' && data !== null && 'content' in data;
}

async function applyOptimistic(
  client: QueryClient,
  readsItem: (item: NotificationView) => boolean,
  nextCount: (count: number) => number,
): Promise<Snapshot> {
  await client.cancelQueries({ queryKey: NOTIFICATIONS_KEY });
  const previous = client.getQueriesData({ queryKey: NOTIFICATIONS_KEY });
  client.setQueriesData({ queryKey: NOTIFICATIONS_KEY }, (data: unknown) => {
    if (typeof data === 'number') {
      return nextCount(data);
    }
    if (isNotificationPage(data)) {
      return {
        ...data,
        content: data.content.map((item) => (readsItem(item) ? { ...item, read: true } : item)),
      };
    }
    return data;
  });
  return previous;
}

function restore(client: QueryClient, previous: Snapshot | undefined): void {
  previous?.forEach(([queryKey, data]) => client.setQueryData(queryKey, data));
}

function useReadFailure() {
  const toast = useToast();
  return (error: unknown): void => {
    if (!(error instanceof ApiError && error.status === 401)) {
      toast.show('읽음으로 표시하지 못했어요. 다시 시도해 주세요.', 'error');
    }
  };
}

export function useMarkRead() {
  const client = useQueryClient();
  const failed = useReadFailure();
  return useMutation({
    mutationKey: markReadMutationKey,
    mutationFn: (id: number) => api<unknown>(`/api/notifications/${id}/read`, { method: 'POST' }),
    onMutate: (id) =>
      applyOptimistic(
        client,
        (item) => item.id === id,
        (count) => Math.max(0, count - 1),
      ),
    onError: (error, _id, previous) => {
      restore(client, previous);
      failed(error);
    },
    onSettled: () => client.invalidateQueries({ queryKey: NOTIFICATIONS_KEY }),
  });
}

export function useMarkAllRead() {
  const client = useQueryClient();
  const failed = useReadFailure();
  const result = useActionResult('모두 읽음으로 표시했어요');
  return useMutation({
    mutationFn: () => api<unknown>('/api/notifications/read-all', { method: 'POST' }),
    onMutate: () =>
      applyOptimistic(
        client,
        () => true,
        () => 0,
      ),
    onSuccess: () => result.succeeded([NOTIFICATIONS_KEY]),
    onError: (error, _variables, previous) => {
      restore(client, previous);
      failed(error);
      void client.invalidateQueries({ queryKey: NOTIFICATIONS_KEY });
    },
  });
}
