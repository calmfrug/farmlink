import type { FormEvent } from 'react';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Link } from '@astryxdesign/core/Link';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { useSearchParams } from 'react-router-dom';
import { useAdminAccessLogs, type AccessLog } from '../../api/hooks/useAdminAccessLogs';
import { AreaError } from '../../components/AreaError';
import { FieldAction } from '../../components/Field';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { formatDateTime } from '../../lib/date';
import { ACCESS_ACTION } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { useForm } from '../../lib/useForm';
import { optionalNonNegativeIntRule, type Rules } from '../../lib/validation';

const SCHEMA: ListSchema = {
  fields: {
    action: { kind: 'oneOf', values: Object.keys(ACCESS_ACTION) },
    adminId: { kind: 'nonNegativeInt' },
  },
};

const COLUMNS = ['일시', '관리자', '행위', '대상 회원', '내용'] as const;

type FilterValues = { action: string; adminId: string };

const FILTER_RULES: Rules<FilterValues> = { adminId: [optionalNonNegativeIntRule] };

function FilterForm({
  initial,
  onSearch,
}: {
  initial: FilterValues;
  onSearch: (values: FilterValues) => void;
}) {
  const form = useForm(initial, FILTER_RULES);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    if (form.validateForSubmit(event.currentTarget)) {
      onSearch(form.values);
    }
  }

  return (
    <form aria-label="접근 기록 검색" noValidate onSubmit={submit}>
      <PagePanel label="검색 조건">
        <HStack gap={3} align="start" wrap="wrap">
          <Select
            label="행위"
            name="action"
            size="medium"
            value={form.values.action}
            onChange={(event) => form.change('action', event.target.value)}
          >
            <option value="">전체</option>
            {Object.entries(ACCESS_ACTION).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
          <Input
            label="관리자 번호"
            name="adminId"
            inputMode="numeric"
            size="medium"
            value={form.values.adminId}
            onChange={(event) => form.change('adminId', event.target.value)}
            onBlur={() => form.blur('adminId')}
            error={form.errors.adminId}
          />
          <FieldAction>
            <Button type="submit">검색</Button>
          </FieldAction>
        </HStack>
      </PagePanel>
    </form>
  );
}

function AccessLogRow({ log }: { log: AccessLog }) {
  const summary = log.summary == null || log.summary === '' ? '-' : log.summary;
  return (
    <TableRow>
      <Td>{formatDateTime(log.createdAt)}</Td>
      <Td>{log.adminName}</Td>
      <Td>{ACCESS_ACTION[log.action]}</Td>
      <Td>
        {log.targetMemberId == null ? (
          '-'
        ) : (
          <Link href={`/admin/members/${log.targetMemberId}`}>{String(log.targetMemberId)}</Link>
        )}
      </Td>
      <Td wrap>{summary}</Td>
    </TableRow>
  );
}

function AccessLogList({
  params,
  page,
  onPage,
  filtered,
}: {
  params: Readonly<Record<string, string>>;
  page: number;
  onPage: (page: number) => void;
  filtered: boolean;
}) {
  const logs = useAdminAccessLogs(params);
  if (logs.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (logs.isError) {
    return <AreaError error={logs.error} onRetry={() => void logs.refetch()} />;
  }
  if (logs.data.totalElements === 0) {
    return <EmptyState message={filtered ? '조건에 맞는 기록이 없어요.' : '접근 기록이 없어요.'} />;
  }
  return (
    <ListBusy busy={logs.isPlaceholderData}>
      <VStack gap={4}>
        <Table columns={COLUMNS}>
          {logs.data.content.map((log) => (
            <AccessLogRow key={log.id} log={log} />
          ))}
        </Table>
        <HStack justify="center">
          <Pagination page={page} totalPages={logs.data.totalPages} onChange={onPage} />
        </HStack>
      </VStack>
    </ListBusy>
  );
}

export function AdminAccessLogsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const params = request.kind === 'ready' ? Object.fromEntries(request.params) : {};
  const filtered = query.values['action'] !== undefined || query.values['adminId'] !== undefined;

  function changePage(next: number): void {
    setSearch((current) => {
      const nextParams = new URLSearchParams(current);
      nextParams.set('page', String(next));
      return nextParams;
    });
  }

  return (
    <Page>
      <PageHeader
        title="접근 기록"
        description="관리자가 개인정보를 열어 보거나 내려받은 기록이에요. 지우거나 고칠 수 없어요."
      />
      <FilterForm
        key={`${query.values['action'] ?? ''}|${query.values['adminId'] ?? ''}`}
        initial={{ action: query.values['action'] ?? '', adminId: query.values['adminId'] ?? '' }}
        onSearch={(values) => setSearch(changeFilters(search, values))}
      />
      <AccessLogList params={params} page={query.page} onPage={changePage} filtered={filtered} />
    </Page>
  );
}
