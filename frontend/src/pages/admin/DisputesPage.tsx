import { useState, type FormEvent } from 'react';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Link } from '@astryxdesign/core/Link';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { useSearchParams } from 'react-router-dom';
import { useAdminDisputes, type DisputeRow } from '../../api/hooks/useAdminDisputes';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { formatDate, formatDateTime } from '../../lib/date';
import { DISPUTE_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';

const COLUMNS = ['번호', '공고', '작업일', '작업자', '구인자', '상태', '접수일시'] as const;
const DEFAULT_STATUS = 'RECEIVED';
const SCHEMA: ListSchema = {
  fields: { status: { kind: 'oneOf', values: Object.keys(DISPUTE_STATUS) } },
};

function statusOf(search: URLSearchParams, parsed: string | undefined): string {
  return search.get('status') === '' ? '' : (parsed ?? DEFAULT_STATUS);
}

function StatusFilter({ initial, onSearch }: { initial: string; onSearch: (s: string) => void }) {
  const [status, setStatus] = useState(initial);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    onSearch(status);
  }

  return (
    <form aria-label="이의 검색" noValidate onSubmit={submit}>
      <PagePanel label="검색 조건">
        <HStack gap={3} align="end">
          <Select
            label="상태"
            name="status"
            size="medium"
            value={status}
            onChange={(event) => setStatus(event.target.value)}
          >
            <option value="">전체</option>
            {Object.entries(DISPUTE_STATUS).map(([value, { label }]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
          <Button type="submit">검색</Button>
        </HStack>
      </PagePanel>
    </form>
  );
}

function DisputeRowView({ dispute }: { dispute: DisputeRow }) {
  return (
    <TableRow>
      <Td>
        <Link href={`/admin/disputes/${dispute.id}`}>{dispute.id}</Link>
      </Td>
      <Td wrap>{dispute.job.title}</Td>
      <Td>{formatDate(dispute.workDate)}</Td>
      <Td>{dispute.worker.name}</Td>
      <Td>{dispute.poster.name}</Td>
      <Td>
        <Badge {...DISPUTE_STATUS[dispute.status]} />
      </Td>
      <Td>{formatDateTime(dispute.createdAt)}</Td>
    </TableRow>
  );
}

function DisputeList({
  params,
  page,
  onPage,
}: {
  params: Readonly<Record<string, string>>;
  page: number;
  onPage: (page: number) => void;
}) {
  const disputes = useAdminDisputes(params);
  if (disputes.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (disputes.isError) {
    return <AreaError error={disputes.error} onRetry={() => void disputes.refetch()} />;
  }
  if (disputes.data.totalElements === 0) {
    return <EmptyState message="조건에 맞는 이의가 없어요." />;
  }
  return (
    <ListBusy busy={disputes.isPlaceholderData}>
      <VStack gap={4}>
        <Table columns={COLUMNS}>
          {disputes.data.content.map((dispute) => (
            <DisputeRowView key={dispute.id} dispute={dispute} />
          ))}
        </Table>
        <HStack justify="center">
          <Pagination page={page} totalPages={disputes.data.totalPages} onChange={onPage} />
        </HStack>
      </VStack>
    </ListBusy>
  );
}

export function DisputesPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const status = statusOf(search, query.values.status);
  const request = toApiRequest(
    { page: query.page, values: status === '' ? {} : { status } },
    SCHEMA,
  );

  function changeStatus(next: string): void {
    setSearch((current) => {
      const nextParams = new URLSearchParams(current);
      nextParams.set('status', next);
      nextParams.delete('page');
      return nextParams;
    });
  }

  function changePage(next: number): void {
    setSearch((current) => {
      const nextParams = new URLSearchParams(current);
      nextParams.set('page', String(next));
      return nextParams;
    });
  }

  return (
    <Page>
      <PageHeader title="출근 이의 목록" />
      <StatusFilter key={status} initial={status} onSearch={changeStatus} />
      {request.kind === 'ready' && (
        <DisputeList
          params={Object.fromEntries(request.params)}
          page={query.page}
          onPage={changePage}
        />
      )}
    </Page>
  );
}
