import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useMarkPaid, useSettlements, type SettlementView } from '../../api/hooks/useSettlements';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { PageHeader } from '../../components/PageHeader';
import { PAGE } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { Segmented } from '../../components/Segmented';
import { formatDateTime } from '../../lib/date';
import { formatWon } from '../../lib/format';
import { SETTLEMENT_STATUS } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { canMarkPaid, type SettlementRole } from './settlementActions';

const ROLES = ['WORKER', 'POSTER'] as const;

const SCHEMA: ListSchema = {
  fields: {
    as: { kind: 'oneOf', values: ROLES },
    status: { kind: 'oneOf', values: Object.keys(SETTLEMENT_STATUS) },
  },
};

const TABS = [
  { value: 'WORKER', label: '작업자' },
  { value: 'POSTER', label: '구인자' },
] as const;

const PAID_NOTICE = '지급 완료로 표시해요. 실제 송금은 하지 않아요.';

function isRole(value: string | undefined): value is SettlementRole {
  return ROLES.some((role) => role === value);
}

function PaidModal({ item, onClose }: { item: SettlementView; onClose: () => void }) {
  const markPaid = useMarkPaid();
  return (
    <Modal
      title="지급 완료로 표시할까요?"
      description={PAID_NOTICE}
      cancelLabel="닫기"
      closeDisabled={markPaid.isPending}
      onClose={onClose}
      actions={
        <Button
          pending={markPaid.isPending}
          className="flex-1"
          disabled={markPaid.isPending}
          onClick={() => markPaid.mutate(item.id, { onSettled: onClose })}
        >
          표시
        </Button>
      }
    />
  );
}

function SettlementRow({
  item,
  role,
  onPaid,
}: {
  item: SettlementView;
  role: SettlementRole;
  onPaid: (item: SettlementView) => void;
}) {
  const counterpart = role === 'WORKER' ? item.poster : item.worker;
  return (
    <tr>
      <Td>{item.jobTitle}</Td>
      <Td>{counterpart.name}</Td>
      <Td>{formatWon(item.dailyWage)}</Td>
      <Td>{`${item.workDays}일`}</Td>
      <Td>{formatWon(item.amount)}</Td>
      <Td>
        <Badge {...SETTLEMENT_STATUS[item.status]} />
      </Td>
      <Td>{item.paidAt === null ? '-' : formatDateTime(item.paidAt)}</Td>
      <Td>{formatDateTime(item.createdAt)}</Td>
      <Td>
        {canMarkPaid(role, item.status) && (
          <Button variant="secondary" size="sm" onClick={() => onPaid(item)}>
            지급 완료
          </Button>
        )}
      </Td>
    </tr>
  );
}

function SettlementList({
  params,
  role,
  page,
  onPage,
}: {
  params: Readonly<Record<string, string>>;
  role: SettlementRole;
  page: number;
  onPage: (page: number) => void;
}) {
  const settlements = useSettlements(params);
  const [paying, setPaying] = useState<SettlementView | null>(null);
  const counterpartColumn = role === 'WORKER' ? '구인자' : '작업자';
  if (settlements.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (settlements.isError) {
    return <AreaError error={settlements.error} onRetry={() => void settlements.refetch()} />;
  }
  if (settlements.data.totalElements === 0) {
    return <EmptyState message="정산 내역이 없어요." />;
  }
  return (
    <div className="flex flex-col gap-4">
      {settlements.data.content.length > 0 && (
        <Table
          columns={[
            '공고',
            counterpartColumn,
            '일당',
            '근무일수',
            '금액',
            '상태',
            '지급 시각',
            '생성 시각',
            '처리',
          ]}
        >
          {settlements.data.content.map((item) => (
            <SettlementRow key={item.id} item={item} role={role} onPaid={setPaying} />
          ))}
        </Table>
      )}
      <div className="flex justify-center">
        <Pagination page={page} totalPages={settlements.data.totalPages} onChange={onPage} />
      </div>
      {paying !== null && <PaidModal item={paying} onClose={() => setPaying(null)} />}
    </div>
  );
}

export function SettlementsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const role = isRole(query.values.as) ? query.values.as : 'WORKER';

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <div className={PAGE}>
      <PageHeader title="정산" />
      <div className="flex flex-wrap items-end gap-4">
        <Segmented
          label="정산 구분"
          options={TABS}
          value={role}
          onChange={(next) => setSearch(changeFilters(search, { as: next }))}
        />
        <Select
          label="상태"
          name="status"
          size="medium"
          className="w-48"
          value={query.values.status ?? ''}
          onChange={(event) => setSearch(changeFilters(search, { status: event.target.value }))}
        >
          <option value="">전체</option>
          {Object.entries(SETTLEMENT_STATUS).map(([value, { label }]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </Select>
      </div>
      {request.kind === 'ready' && (
        <SettlementList
          params={{ ...Object.fromEntries(request.params), as: role }}
          role={role}
          page={query.page}
          onPage={changePage}
        />
      )}
    </div>
  );
}
