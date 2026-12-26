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
import type { QueryValues } from '../paths';
import type { components } from '../schema';
import { useActionResult } from './useApplications';
import { useListQuery } from '../listQuery';

export type NotificationView = components['schemas']['NotificationItem'];
export type NotificationPage = components['schemas']['PageResponseNotificationItem'];

const NOTIFICATIONS_KEY: QueryKey = ['notifications'];
export const markReadMutationKey: MutationKey = ['notifications', 'markRead'];
export const unreadCountQueryKey: QueryKey = ['notifications', 'unreadCount'];

export function useNotifications(params: QueryValues<'/api/notifications'>) {
  return useListQuery({
    queryKey: ['notifications', 'list', params],
    queryFn: ({ signal }) => api('GET', '/api/notifications', { query: params, signal }),
  });
}

export function useUnreadCount() {
  return useQuery({
    queryKey: unreadCountQueryKey,
    queryFn: async ({ signal }) =>
      (await api('GET', '/api/notifications/unread-count', { signal })).count,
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
    mutationFn: (id: number) => api('POST', '/api/notifications/{id}/read', { path: { id } }),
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
    mutationFn: () => api('POST', '/api/notifications/read-all'),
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
