import { HStack, VStack } from '@astryxdesign/core/Layout';
import { useNavigate, useSearchParams } from 'react-router-dom';
import {
  useMarkAllRead,
  useMarkRead,
  useNotifications,
  useUnreadCount,
  type NotificationView,
} from '../../api/hooks/useNotifications';
import type { QueryValues } from '../../api/paths';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { RowList } from '../../components/RowList';
import { addDays, formatDate, formatDateTime, formatTime, todayKst } from '../../lib/date';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { notificationPath } from '../../lib/notifications';
import { usePageChange } from '../../lib/usePageChange';

const SCHEMA: ListSchema<'/api/notifications'> = { fields: {} };

type Day = 'today' | 'yesterday' | 'earlier';

const DAYS: readonly { day: Day; title: string }[] = [
  { day: 'today', title: '오늘' },
  { day: 'yesterday', title: '어제' },
  { day: 'earlier', title: '그 전' },
];

function dayOf(createdAt: string, today: string): Day {
  const date = formatDate(createdAt);
  if (date >= today) {
    return 'today';
  }
  return date === addDays(today, -1) ? 'yesterday' : 'earlier';
}

function NotificationGroups({ items }: { items: readonly NotificationView[] }) {
  const today = todayKst();
  return DAYS.map(({ day, title }) => {
    const group = items.filter((item) => dayOf(item.createdAt, today) === day);
    return (
      group.length > 0 && (
        <section key={day} className="notification-group">
          <h2>{title}</h2>
          <RowList label={title}>
            {group.map((item) => (
              <NotificationRow key={item.id} item={item} day={day} />
            ))}
          </RowList>
        </section>
      )
    );
  });
}

function NotificationRow({ item, day }: { item: NotificationView; day: Day }) {
  const navigate = useNavigate();
  const markRead = useMarkRead();

  function open(): void {
    if (!item.read) {
      markRead.mutate(item.id);
    }
    const path = notificationPath(item.type, item.jobPostId ?? null);
    if (path !== null) {
      void navigate(path);
    }
  }

  return (
    <li>
      <button type="button" className="notification" onClick={open}>
        {!item.read && <small>새 알림</small>}{' '}
        {item.read ? <i>{item.message}</i> : <b>{item.message}</b>}{' '}
        <time dateTime={item.createdAt}>
          {day === 'earlier' ? formatDateTime(item.createdAt) : formatTime(item.createdAt)}
        </time>
      </button>
    </li>
  );
}

function NotificationList({
  params,
  page,
  onPage,
}: {
  params: QueryValues<'/api/notifications'>;
  page: number;
  onPage: (page: number) => void;
}) {
  const notifications = useNotifications(params);
  return (
    <QueryArea query={notifications} rows={4}>
      {(data) => {
        if (data.totalElements === 0) {
          return <EmptyState message="알림이 없어요." />;
        }
        return (
          <ListBusy busy={notifications.isPlaceholderData}>
            <VStack gap={4}>
              <NotificationGroups items={data.content} />
              <HStack justify="center">
                <Pagination page={page} totalPages={data.totalPages} onChange={onPage} />
              </HStack>
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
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
  const [search] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const changePage = usePageChange();

  return (
    <Page width="slim">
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
