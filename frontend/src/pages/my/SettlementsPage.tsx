import { HStack, VStack } from '@astryxdesign/core/Layout';
import { useCallback, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useMarkPaid, useSettlements, type SettlementView } from '../../api/hooks/useSettlements';
import type { QueryValues } from '../../api/paths';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { Chips } from '../../components/Chips';
import { EmptyState } from '../../components/EmptyState';
import { ImpactTarget } from '../../components/ImpactTarget';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Row, RowList } from '../../components/RowList';
import { StatusTag } from '../../components/StatusTag';
import { Modal } from '../../components/Modal';
import { Segmented } from '../../components/Segmented';
import { formatDate } from '../../lib/date';
import { formatWon } from '../../lib/format';
import { useHitstop } from '../../lib/impact';
import { SETTLEMENT_STATUS } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { workedPayText } from '../../lib/workTime';
import { canMarkPaid, type SettlementRole } from './settlementActions';
import { usePageChange } from '../../lib/usePageChange';

const ROLES = ['WORKER', 'POSTER'] as const;

const SCHEMA: ListSchema<'/api/settlements'> = {
  fields: {
    as: { kind: 'oneOf', values: ROLES },
    status: { kind: 'oneOf', values: Object.keys(SETTLEMENT_STATUS) },
  },
};

const TABS = [
  { value: 'WORKER', label: '작업자' },
  { value: 'POSTER', label: '구인자' },
] as const;

const STATUS_OPTIONS = [
  { value: '', label: '전체' },
  ...Object.entries(SETTLEMENT_STATUS).map(([value, { label }]) => ({ value, label })),
];

const PAY_NOTICE: Record<SettlementRole, string> = {
  WORKER: '급여는 구인자가 직접 보내요. farmlink는 기록만 남겨요.',
  POSTER: '급여는 작업자에게 직접 보내 주세요. farmlink는 기록만 남겨요.',
};

const PAID_NOTICE = '지급 완료로 표시해요. 실제 송금은 하지 않아요.';

function isRole(value: string | undefined): value is SettlementRole {
  return ROLES.some((role) => role === value);
}

function PaidModal({
  item,
  onPaid,
  onClose,
}: {
  item: SettlementView;
  onPaid: (id: number) => void;
  onClose: () => void;
}) {
  const hold = useHitstop();
  const markPaid = useMarkPaid(hold);
  return (
    <Modal
      title="지급 완료로 표시할까요?"
      description={PAID_NOTICE}
      cancelLabel="닫기"
      closeDisabled={markPaid.isPending}
      onClose={onClose}
      action={{
        label: '표시',
        pending: markPaid.isPending,
        onAction: () =>
          markPaid.mutate(item.id, { onSuccess: () => onPaid(item.id), onSettled: onClose }),
      }}
    />
  );
}

function SettlementRow({
  item,
  role,
  emphasized,
  onEmphasized,
  onPaid,
}: {
  item: SettlementView;
  role: SettlementRole;
  emphasized: boolean;
  onEmphasized: () => void;
  onPaid: (item: SettlementView) => void;
}) {
  const counterpart = role === 'WORKER' ? item.poster : item.worker;
  return (
    <Row
      title={item.jobTitle}
      note={[
        counterpart.name,
        workedPayText(item),
        item.paidAt == null
          ? `${formatDate(item.createdAt)} 생성`
          : `${formatDate(item.paidAt)} 지급`,
      ]}
      end={
        <>
          <strong className="pay">{formatWon(item.amount)}</strong>
          <ImpactTarget active={emphasized} onDone={onEmphasized}>
            <StatusTag {...SETTLEMENT_STATUS[item.status]} />
          </ImpactTarget>
          {canMarkPaid(role, item.status) && (
            <Button onClick={() => onPaid(item)}>지급 완료</Button>
          )}
        </>
      }
    />
  );
}

function SettlementList({
  params,
  role,
  page,
  onPage,
}: {
  params: QueryValues<'/api/settlements'>;
  role: SettlementRole;
  page: number;
  onPage: (page: number) => void;
}) {
  const settlements = useSettlements(params);
  const [paying, setPaying] = useState<SettlementView | null>(null);
  const [emphasizedId, setEmphasizedId] = useState<number | null>(null);
  const clearEmphasis = useCallback(() => setEmphasizedId(null), []);
  const shownIds = settlements.data?.content.map((item) => item.id);
  if (shownIds !== undefined && emphasizedId !== null && !shownIds.includes(emphasizedId)) {
    setEmphasizedId(null);
  }
  return (
    <QueryArea query={settlements} rows={4}>
      {(data) => {
        if (data.totalElements === 0) {
          return <EmptyState message="정산 내역이 없어요." />;
        }
        return (
          <ListBusy busy={settlements.isPlaceholderData}>
            <VStack gap={4}>
              {data.content.length > 0 && (
                <RowList label="정산">
                  {data.content.map((item) => (
                    <SettlementRow
                      key={item.id}
                      item={item}
                      role={role}
                      emphasized={emphasizedId === item.id}
                      onEmphasized={clearEmphasis}
                      onPaid={setPaying}
                    />
                  ))}
                </RowList>
              )}
              <HStack justify="center">
                <Pagination page={page} totalPages={data.totalPages} onChange={onPage} />
              </HStack>
              {paying !== null && (
                <PaidModal item={paying} onPaid={setEmphasizedId} onClose={() => setPaying(null)} />
              )}
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
  );
}

export function SettlementsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const role = isRole(query.values.as) ? query.values.as : 'WORKER';
  const changePage = usePageChange();

  return (
    <Page>
      <PageHeader
        title="정산"
        description={PAY_NOTICE[role]}
        action={
          <Segmented
            label="정산 구분"
            options={TABS}
            value={role}
            onChange={(next) => setSearch(changeFilters(search, { as: next }))}
          />
        }
      />
      <Chips
        label="상태"
        options={STATUS_OPTIONS}
        value={query.values.status ?? ''}
        onChange={(status) => setSearch(changeFilters(search, { status }))}
      />
      {request.kind === 'ready' && (
        <SettlementList
          params={{ ...Object.fromEntries(request.params), as: role }}
          role={role}
          page={query.page}
          onPage={changePage}
        />
      )}
    </Page>
  );
}
