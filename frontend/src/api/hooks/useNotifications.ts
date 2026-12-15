import {
  useMutation,
  useQuery,
  useQueryClient,
  type MutationKey,
  type QueryKey,
} from '@tanstack/react-query';
import { api } from '../client';
import type { components } from '../schema';
import { useActionResult } from './useApplications';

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
  return useQuery({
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

export function useMarkRead() {
  const client = useQueryClient();
  return useMutation({
    mutationKey: markReadMutationKey,
    mutationFn: (id: number) => api<unknown>(`/api/notifications/${id}/read`, { method: 'POST' }),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: NOTIFICATIONS_KEY });
    },
  });
}

export function useMarkAllRead() {
  const result = useActionResult('모두 읽음으로 표시했어요');
  return useMutation({
    mutationFn: () => api<unknown>('/api/notifications/read-all', { method: 'POST' }),
    onSuccess: () => result.succeeded([NOTIFICATIONS_KEY]),
    onError: (error) => result.failed(error, [NOTIFICATIONS_KEY]),
  });
}
