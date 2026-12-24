import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { useCallback, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useMarkPaid, useSettlements, type SettlementView } from '../../api/hooks/useSettlements';
import { QueryArea } from '../../components/QueryArea';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { ImpactTarget } from '../../components/ImpactTarget';
import { MobileList, MobileListItem } from '../../components/MobileList';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { Segmented } from '../../components/Segmented';
import { formatDate, formatDateTime } from '../../lib/date';
import { formatWon } from '../../lib/format';
import { useHitstop } from '../../lib/impact';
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

function SettlementStatus({
  item,
  emphasized,
  onEmphasized,
}: {
  item: SettlementView;
  emphasized: boolean;
  onEmphasized: () => void;
}) {
  return (
    <ImpactTarget active={emphasized} onDone={onEmphasized}>
      <Badge {...SETTLEMENT_STATUS[item.status]} />
    </ImpactTarget>
  );
}

function SettlementActions({
  item,
  role,
  onPaid,
}: {
  item: SettlementView;
  role: SettlementRole;
  onPaid: (item: SettlementView) => void;
}) {
  if (!canMarkPaid(role, item.status)) {
    return null;
  }
  return (
    <Button variant="secondary" size="sm" onClick={() => onPaid(item)}>
      지급 완료
    </Button>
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
    <TableRow>
      <Td wrap>{item.jobTitle}</Td>
      <Td>{counterpart.name}</Td>
      <Td align="end">{formatWon(item.dailyWage)}</Td>
      <Td align="end">{`${item.workDays}일`}</Td>
      <Td align="end">{formatWon(item.amount)}</Td>
      <Td>
        <SettlementStatus item={item} emphasized={emphasized} onEmphasized={onEmphasized} />
      </Td>
      <Td numeric>{item.paidAt === null ? '-' : formatDateTime(item.paidAt)}</Td>
      <Td numeric>{formatDateTime(item.createdAt)}</Td>
      <Td>
        <SettlementActions item={item} role={role} onPaid={onPaid} />
      </Td>
    </TableRow>
  );
}

function SettlementItem({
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
    <MobileListItem
      title={<Text weight="bold">{item.jobTitle}</Text>}
      status={<SettlementStatus item={item} emphasized={emphasized} onEmphasized={onEmphasized} />}
      amount={formatWon(item.amount)}
      details={[
        `일당 ${formatWon(item.dailyWage)}`,
        `${item.workDays}일`,
        counterpart.name,
        item.paidAt === null ? null : `${formatDate(item.paidAt)} 지급`,
      ]}
      actions={
        canMarkPaid(role, item.status) ? (
          <SettlementActions item={item} role={role} onPaid={onPaid} />
        ) : null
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
  params: Readonly<Record<string, string>>;
  role: SettlementRole;
  page: number;
  onPage: (page: number) => void;
}) {
  const settlements = useSettlements(params);
  const narrow = useMediaQuery('(max-width: 820px)');
  const [paying, setPaying] = useState<SettlementView | null>(null);
  const [emphasizedId, setEmphasizedId] = useState<number | null>(null);
  const clearEmphasis = useCallback(() => setEmphasizedId(null), []);
  const shownIds = settlements.data?.content.map((item) => item.id);
  if (shownIds !== undefined && emphasizedId !== null && !shownIds.includes(emphasizedId)) {
    setEmphasizedId(null);
  }
  const counterpartColumn = role === 'WORKER' ? '구인자' : '작업자';
  return (
    <QueryArea query={settlements} rows={4}>
      {(data) => {
        if (data.totalElements === 0) {
          return <EmptyState message="정산 내역이 없어요." />;
        }
        return (
          <ListBusy busy={settlements.isPlaceholderData}>
            <VStack gap={4}>
              {data.content.length > 0 &&
                (narrow ? (
                  <MobileList label="정산">
                    {data.content.map((item) => (
                      <SettlementItem
                        key={item.id}
                        item={item}
                        role={role}
                        emphasized={emphasizedId === item.id}
                        onEmphasized={clearEmphasis}
                        onPaid={setPaying}
                      />
                    ))}
                  </MobileList>
                ) : (
                  <Table
                    columns={[
                      '공고',
                      counterpartColumn,
                      { label: '일당', align: 'end' },
                      { label: '근무일수', align: 'end' },
                      { label: '금액', align: 'end' },
                      '상태',
                      '지급 시각',
                      '생성 시각',
                      '처리',
                    ]}
                  >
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
                  </Table>
                ))}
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

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <Page>
      <PageHeader title="정산" />
      <HStack gap={4} wrap="wrap" align="end">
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
      </HStack>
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
