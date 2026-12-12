import { useIsMutating } from '@tanstack/react-query';
import { useNavigate, useSearchParams } from 'react-router-dom';
import {
  markReadMutationKey,
  useMarkAllRead,
  useMarkRead,
  useNotifications,
  useUnreadCount,
  type NotificationsParams,
  type NotificationView,
} from '../../api/hooks/useNotifications';
import { ApiError } from '../../api/client';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { SkeletonRows } from '../../components/Skeleton';
import { TRANSITION } from '../../components/styles';
import { formatDateTime } from '../../lib/date';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { notificationPath } from '../../lib/notifications';

const SCHEMA: ListSchema = { fields: {} };

function NotificationRow({ item }: { item: NotificationView }) {
  const navigate = useNavigate();
  const markRead = useMarkRead();
  const marking = useIsMutating({ mutationKey: markReadMutationKey }) > 0;

  async function open(): Promise<void> {
    if (!item.read) {
      try {
        await markRead.mutateAsync(item.id);
      } catch (error) {
        if (error instanceof ApiError && error.status === 401) {
          return;
        }
      }
    }
    const path = notificationPath(item.type, item.jobPostId);
    if (path !== null) {
      void navigate(path);
    }
  }

  return (
    <li>
      <button
        type="button"
        disabled={marking}
        onClick={() => void open()}
        className={`flex w-full items-center justify-between gap-4 rounded-2xl bg-surface px-5 py-4 text-left hover:bg-tint focus-visible:ring-2 focus-visible:ring-accent ${TRANSITION} ${item.read ? 'text-text-sub' : 'font-bold text-text'}`}
      >
        <span className="flex flex-col gap-1">
          <span>{item.message}</span>
          <span className="text-sm font-normal text-text-sub">
            {formatDateTime(item.createdAt)}
          </span>
        </span>
        {!item.read && <span className="text-sm text-accent">새 알림</span>}
      </button>
    </li>
  );
}

function NotificationList({
  params,
  page,
  onPage,
}: {
  params: NotificationsParams;
  page: number;
  onPage: (page: number) => void;
}) {
  const notifications = useNotifications(params);
  if (notifications.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (notifications.isError) {
    return <AreaError error={notifications.error} onRetry={() => void notifications.refetch()} />;
  }
  if (notifications.data.totalElements === 0) {
    return <EmptyState message="알림이 없습니다." />;
  }
  return (
    <div className="flex flex-col gap-4">
      {notifications.data.content.length > 0 && (
        <ul className="flex flex-col gap-2">
          {notifications.data.content.map((item) => (
            <NotificationRow key={item.id} item={item} />
          ))}
        </ul>
      )}
      <div className="flex justify-center">
        <Pagination page={page} totalPages={notifications.data.totalPages} onChange={onPage} />
      </div>
    </div>
  );
}

function MarkAllReadButton() {
  const unread = useUnreadCount();
  const markAll = useMarkAllRead();
  return (
    <Button
      variant="secondary"
      disabled={unread.data === 0 || markAll.isPending}
      onClick={() => markAll.mutate()}
    >
      모두 읽음
    </Button>
  );
}

export function NotificationsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <div className="flex flex-col gap-6 pb-10 pt-10">
      <div className="flex items-center justify-between gap-4">
        <h1 className="text-2xl font-bold tracking-tight text-text">알림</h1>
        <MarkAllReadButton />
      </div>
      {request.kind === 'ready' && (
        <NotificationList
          params={Object.fromEntries(request.params)}
          page={query.page}
          onPage={changePage}
        />
      )}
    </div>
  );
}
