import { HStack, VStack } from '@astryxdesign/core/Layout';
import { List, ListItem } from '@astryxdesign/core/List';
import { Text } from '@astryxdesign/core/Text';
import { useNavigate, useSearchParams } from 'react-router-dom';
import {
  useMarkAllRead,
  useMarkRead,
  useNotifications,
  useUnreadCount,
  type NotificationsParams,
  type NotificationView,
} from '../../api/hooks/useNotifications';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { formatDateTime } from '../../lib/date';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { notificationPath } from '../../lib/notifications';

const SCHEMA: ListSchema = { fields: {} };

function NotificationRow({ item }: { item: NotificationView }) {
  const navigate = useNavigate();
  const markRead = useMarkRead();

  function open(): void {
    if (!item.read) {
      markRead.mutate(item.id);
    }
    const path = notificationPath(item.type, item.jobPostId);
    if (path !== null) {
      void navigate(path);
    }
  }

  return (
    <ListItem
      onClick={open}
      label={
        <HStack gap={3} align="center" wrap="wrap">
          <Text weight={item.read ? 'normal' : 'bold'}>{item.message}</Text>
          {!item.read && <Text color="accent">새 알림</Text>}
        </HStack>
      }
      description={<Text type="supporting">{formatDateTime(item.createdAt)}</Text>}
    />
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
    return <EmptyState message="알림이 없어요." />;
  }
  return (
    <ListBusy busy={notifications.isPlaceholderData}>
      <VStack gap={4}>
        {notifications.data.content.length > 0 && (
          <List>
            {notifications.data.content.map((item) => (
              <NotificationRow key={item.id} item={item} />
            ))}
          </List>
        )}
        <HStack justify="center">
          <Pagination page={page} totalPages={notifications.data.totalPages} onChange={onPage} />
        </HStack>
      </VStack>
    </ListBusy>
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
    <Page>
      <PageHeader title="알림" action={<MarkAllReadButton />} />
      {request.kind === 'ready' && (
        <NotificationList
          params={Object.fromEntries(request.params)}
          page={query.page}
          onPage={changePage}
        />
      )}
    </Page>
  );
}
