import { Fragment, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  usePushList,
  usePushSummary,
  useRetryPush,
  type OutboxItem,
} from '../../api/hooks/useAdminPush';
import type { QueryValues } from '../../api/paths';
import { AdminList } from '../../components/AdminList';
import { AdminPage } from '../../components/AdminPage';
import { Button } from '../../components/Button';
import { Chips } from '../../components/Chips';
import { DataTable } from '../../components/DataTable';
import { Modal } from '../../components/Modal';
import { QueryArea } from '../../components/QueryArea';
import { StatusTag } from '../../components/StatusTag';
import { formatDateTime } from '../../lib/date';
import { PUSH_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { useStatusFilter } from './useStatusFilter';

const SCHEMA: ListSchema<'/api/admin/push-outbox'> = {
  fields: { status: { kind: 'oneOf', values: Object.keys(PUSH_STATUS) } },
};

const COLUMNS = [
  { label: '알림 문구', kind: 'text' },
  '상태',
  '관리',
  { label: '마지막 오류', kind: 'text' },
  { label: '시도 횟수', kind: 'number' },
  '알림 종류',
  '받는 회원 ID',
  '만든 시각',
] as const;

type Summary = NonNullable<ReturnType<typeof usePushSummary>['data']>;

function optionsOf(summary: Summary | undefined) {
  const counts =
    summary === undefined
      ? undefined
      : { ...summary, all: summary.failed + summary.pending + summary.sent + summary.skipped };
  return [
    { value: 'FAILED', label: PUSH_STATUS.FAILED.label, count: counts?.failed },
    { value: 'PENDING', label: PUSH_STATUS.PENDING.label, count: counts?.pending },
    { value: 'SENT', label: PUSH_STATUS.SENT.label, count: counts?.sent },
    { value: 'SKIPPED', label: PUSH_STATUS.SKIPPED.label, count: counts?.skipped },
    { value: '', label: '전체', count: counts?.all },
  ];
}

function RetryModal({ item, onClose }: { item: OutboxItem; onClose: () => void }) {
  const retry = useRetryPush();
  return (
    <Modal
      title="다시 보낼까요?"
      description="푸시를 다시 보내요. 결과는 이 목록에 나와요."
      cancelLabel="닫기"
      closeDisabled={retry.isPending}
      onClose={onClose}
      action={{
        label: '다시 보내기',
        pending: retry.isPending,
        onAction: () => retry.mutate(item.id, { onSettled: onClose }),
      }}
    />
  );
}

function rowOf(item: OutboxItem, onRetry: (item: OutboxItem) => void) {
  return {
    key: item.id,
    cells: [
      item.message ?? '-',
      <StatusTag {...PUSH_STATUS[item.status]} />,
      item.status === 'FAILED' ? (
        <Button variant="secondary" size="sm" onClick={() => onRetry(item)}>
          다시 보내기
        </Button>
      ) : (
        '-'
      ),
      item.lastError ?? '-',
      item.attemptCount,
      <code>
        {item.type.split(/(?<=_)/).map((part) => (
          <Fragment key={part}>
            {part}
            <wbr />
          </Fragment>
        ))}
      </code>,
      item.memberId,
      formatDateTime(item.createdAt),
    ],
  };
}

function PushList({
  params,
  sending,
  page,
}: {
  params: QueryValues<'/api/admin/push-outbox'>;
  sending: boolean;
  page: number;
}) {
  const list = usePushList(params, sending);
  const [retrying, setRetrying] = useState<OutboxItem | null>(null);
  return (
    <>
      <AdminList query={list} empty="해당하는 발송 기록이 없어요." page={page}>
        {(items) => (
          <DataTable
            caption="발송 기록"
            columns={COLUMNS}
            rows={items.map((item) => rowOf(item, setRetrying))}
          />
        )}
      </AdminList>
      {retrying !== null && <RetryModal item={retrying} onClose={() => setRetrying(null)} />}
    </>
  );
}

export function AdminPushPage() {
  const [search] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const summary = usePushSummary();
  const [status, changeStatus] = useStatusFilter(query.values.status, 'FAILED');
  const request = toApiRequest(
    { page: query.page, values: status === '' ? {} : { status } },
    SCHEMA,
  );

  return (
    <AdminPage title="외부 알림 발송 현황">
      <QueryArea query={summary} rows={1}>
        {() => <p className="sub">상태 옆 숫자는 최근 7일 동안 보낼 차례가 된 알림 수예요.</p>}
      </QueryArea>
      <Chips
        label="상태"
        options={optionsOf(summary.data)}
        value={status}
        onChange={changeStatus}
      />
      {request.kind === 'ready' && (
        <PushList
          params={Object.fromEntries(request.params)}
          sending={(summary.data?.pending ?? 0) > 0}
          page={query.page}
        />
      )}
    </AdminPage>
  );
}
