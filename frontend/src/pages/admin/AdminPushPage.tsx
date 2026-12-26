import { useState } from 'react';
import { Card } from '@astryxdesign/core/Card';
import { Grid } from '@astryxdesign/core/Grid';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import { TableRow } from '@astryxdesign/core/Table';
import { useSearchParams } from 'react-router-dom';
import {
  usePushList,
  usePushSummary,
  useRetryPush,
  type OutboxItem,
} from '../../api/hooks/useAdminPush';
import type { QueryValues } from '../../api/paths';
import { QueryArea } from '../../components/QueryArea';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { FilterChips } from '../../components/FilterChips';
import { ListBusy } from '../../components/ListBusy';
import { Modal } from '../../components/Modal';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { Table, Td } from '../../components/Table';
import { formatDateTime } from '../../lib/date';
import { PUSH_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { usePageChange } from '../../lib/usePageChange';

const DEFAULT_STATUS = 'FAILED';
const SCHEMA: ListSchema<'/api/admin/push-outbox'> = {
  fields: { status: { kind: 'oneOf', values: Object.keys(PUSH_STATUS) } },
};

const STATUS_OPTIONS = [
  { value: '', label: '전체' },
  ...Object.entries(PUSH_STATUS).map(([value, { label }]) => ({ value, label })),
];

const SUMMARY_FIELDS = [
  ['PENDING', 'pending'],
  ['SENT', 'sent'],
  ['SKIPPED', 'skipped'],
  ['FAILED', 'failed'],
] as const;

const COLUMNS = [
  'ID',
  '상태',
  '',
  '알림 종류',
  '알림 문구',
  '받는 회원 ID',
  { label: '시도 횟수', align: 'end' },
  '마지막 오류',
  '만든 시각',
] as const;

function statusOf(search: URLSearchParams, parsed: string | undefined): string {
  return search.get('status') === '' ? '' : (parsed ?? DEFAULT_STATUS);
}

function SummaryCard({ label, value }: { label: string; value: number }) {
  return (
    <Card role="region" aria-label={label}>
      <VStack gap={1}>
        <Text color="secondary">{label}</Text>
        <Text type="large" weight="semibold" hasTabularNumbers>
          {value}
        </Text>
      </VStack>
    </Card>
  );
}

function PushSummary({ summary }: { summary: ReturnType<typeof usePushSummary> }) {
  return (
    <QueryArea query={summary} rows={1}>
      {(data) => (
        <VStack gap={2}>
          <Text color="secondary">최근 7일 동안 보낼 차례가 된 알림이에요.</Text>
          <Grid columns={{ minWidth: 140 }} gap={4}>
            {SUMMARY_FIELDS.map(([status, field]) => (
              <SummaryCard key={status} label={PUSH_STATUS[status].label} value={data[field]} />
            ))}
          </Grid>
        </VStack>
      )}
    </QueryArea>
  );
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

function PushRow({ item, onRetry }: { item: OutboxItem; onRetry: () => void }) {
  return (
    <TableRow>
      <Td>{item.id}</Td>
      <Td>
        <Badge {...PUSH_STATUS[item.status]} />
      </Td>
      <Td>
        {item.status === 'FAILED' && (
          <Button variant="outline" size="sm" onClick={onRetry}>
            다시 보내기
          </Button>
        )}
      </Td>
      <Td>{item.type}</Td>
      <Td wrap>{item.message ?? '-'}</Td>
      <Td>{item.memberId}</Td>
      <Td align="end">{item.attemptCount}</Td>
      <Td wrap>{item.lastError ?? '-'}</Td>
      <Td>{formatDateTime(item.createdAt)}</Td>
    </TableRow>
  );
}

function PushList({
  params,
  sending,
  page,
  onPage,
}: {
  params: QueryValues<'/api/admin/push-outbox'>;
  sending: boolean;
  page: number;
  onPage: (page: number) => void;
}) {
  const list = usePushList(params, sending);
  const [retrying, setRetrying] = useState<OutboxItem | null>(null);
  return (
    <>
      <PushListView list={list} page={page} onPage={onPage} onRetry={setRetrying} />
      {retrying !== null && <RetryModal item={retrying} onClose={() => setRetrying(null)} />}
    </>
  );
}

function PushListView({
  list,
  page,
  onPage,
  onRetry,
}: {
  list: ReturnType<typeof usePushList>;
  page: number;
  onPage: (page: number) => void;
  onRetry: (item: OutboxItem) => void;
}) {
  return (
    <QueryArea query={list} rows={5}>
      {(data) => {
        if (data.totalElements === 0) {
          return <EmptyState message="해당하는 발송 기록이 없어요." />;
        }
        const emptyPage = data.content.length === 0;
        return (
          <ListBusy busy={list.isPlaceholderData}>
            <VStack gap={4}>
              {!emptyPage && (
                <Table columns={COLUMNS}>
                  {data.content.map((item) => (
                    <PushRow key={item.id} item={item} onRetry={() => onRetry(item)} />
                  ))}
                </Table>
              )}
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

export function AdminPushPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const summary = usePushSummary();
  const status = statusOf(search, query.values.status);
  const request = toApiRequest(
    { page: query.page, values: status === '' ? {} : { status } },
    SCHEMA,
  );

  function changeStatus(next: string): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('status', next);
      params.delete('page');
      return params;
    });
  }

  const changePage = usePageChange();

  return (
    <Page>
      <PageHeader title="외부 알림 발송 현황" />
      <PushSummary summary={summary} />
      <FilterChips label="상태" options={STATUS_OPTIONS} value={status} onChange={changeStatus} />
      {request.kind === 'ready' && (
        <PushList
          params={Object.fromEntries(request.params)}
          sending={(summary.data?.pending ?? 0) > 0}
          page={query.page}
          onPage={changePage}
        />
      )}
    </Page>
  );
}
