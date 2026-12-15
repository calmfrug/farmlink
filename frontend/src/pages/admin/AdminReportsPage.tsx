import { Link } from '@astryxdesign/core/Link';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { useState, type FormEvent } from 'react';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { useSearchParams } from 'react-router-dom';
import { useAdminReports, type ReportRow } from '../../api/hooks/useAdminReports';
import { useCodes, type CodeOption } from '../../api/hooks/useCodes';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { FieldAction } from '../../components/Field';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { formatDate } from '../../lib/date';
import { REPORT_STATUS } from '../../lib/labels';
import {
  changeFilters,
  parseListQuery,
  toApiRequest,
  type ListQuery,
  type ListSchema,
} from '../../lib/listParams';
import { periodRule } from '../../lib/validation';

const COLUMNS = ['번호', '피신고자', '사유 유형', '공고·구직 글', '상태', '접수일'] as const;

type FilterValues = { status: string; reasonType: string; from: string; to: string };

function listSchema(reasons: readonly CodeOption[]): ListSchema {
  return {
    fields: {
      status: { kind: 'oneOf', values: Object.keys(REPORT_STATUS) },
      reasonType: { kind: 'oneOf', values: reasons.map((reason) => reason.code) },
      from: { kind: 'date' },
      to: { kind: 'date' },
    },
    ranges: [['from', 'to']],
    limitsPeriod: true,
  };
}

function filterValuesOf(query: ListQuery): FilterValues {
  const value = (key: keyof FilterValues) => query.values[key] ?? '';
  return {
    status: value('status'),
    reasonType: value('reasonType'),
    from: value('from'),
    to: value('to'),
  };
}

type FilterBarProps = {
  reasons: readonly CodeOption[];
  initial: FilterValues;
  urlRangeError: string | null;
  onSearch: (values: FilterValues) => void;
};

function FilterBar({ reasons, initial, urlRangeError, onSearch }: FilterBarProps) {
  const [values, setValues] = useState(initial);
  const [rangeError, setRangeError] = useState(urlRangeError);

  function change(key: keyof FilterValues, value: string): void {
    setValues({ ...values, [key]: value });
    setRangeError(null);
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const message = periodRule(values.from, values.to);
    setRangeError(message);
    if (message === null) {
      onSearch(values);
    }
  }

  return (
    <form aria-label="신고 검색" noValidate onSubmit={submit}>
      <PagePanel label="검색 조건">
        <HStack gap={3} align="start" wrap="wrap">
          <Select
            label="상태"
            name="status"
            size="medium"
            value={values.status}
            onChange={(event) => change('status', event.target.value)}
          >
            <option value="">전체</option>
            {Object.entries(REPORT_STATUS).map(([value, { label }]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
          <Select
            label="사유 유형"
            name="reasonType"
            size="medium"
            value={values.reasonType}
            onChange={(event) => change('reasonType', event.target.value)}
          >
            <option value="">전체</option>
            {reasons.map((reason) => (
              <option key={reason.code} value={reason.code}>
                {reason.codeName}
              </option>
            ))}
          </Select>
          <Input
            label="접수일 시작"
            name="from"
            type="date"
            size="medium"
            value={values.from}
            onChange={(event) => change('from', event.target.value)}
          />
          <Input
            label="접수일 종료"
            name="to"
            type="date"
            size="medium"
            value={values.to}
            onChange={(event) => change('to', event.target.value)}
            error={rangeError}
          />
          <FieldAction>
            <Button type="submit">검색</Button>
          </FieldAction>
        </HStack>
      </PagePanel>
    </form>
  );
}

function ReportRowView({ report }: { report: ReportRow }) {
  return (
    <TableRow>
      <Td>
        <Link href={`/admin/reports/${report.id}`}>{report.id}</Link>
      </Td>
      <Td>{report.target.name}</Td>
      <Td>{report.reasonName}</Td>
      <Td wrap>{report.jobTitle ?? report.seekerPostTitle ?? '-'}</Td>
      <Td>
        <Badge {...REPORT_STATUS[report.status]} />
      </Td>
      <Td>{formatDate(report.createdAt)}</Td>
    </TableRow>
  );
}

function ReportList({
  params,
  page,
  onPage,
}: {
  params: Readonly<Record<string, string>>;
  page: number;
  onPage: (page: number) => void;
}) {
  const reports = useAdminReports(params);
  if (reports.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (reports.isError) {
    return <AreaError error={reports.error} onRetry={() => void reports.refetch()} />;
  }
  if (reports.data.totalElements === 0) {
    return <EmptyState message="조건에 맞는 신고가 없어요." />;
  }
  return (
    <ListBusy busy={reports.isPlaceholderData}>
      <VStack gap={4}>
        <Table columns={COLUMNS}>
          {reports.data.content.map((report) => (
            <ReportRowView key={report.id} report={report} />
          ))}
        </Table>
        <HStack justify="center">
          <Pagination page={page} totalPages={reports.data.totalPages} onChange={onPage} />
        </HStack>
      </VStack>
    </ListBusy>
  );
}

function Reports({ reasons }: { reasons: readonly CodeOption[] }) {
  const [search, setSearch] = useSearchParams();
  const schema = listSchema(reasons);
  const query = parseListQuery(search, schema);
  const request = toApiRequest(query, schema);
  const filters = filterValuesOf(query);

  function changePage(next: number): void {
    setSearch((current) => {
      const nextParams = new URLSearchParams(current);
      nextParams.set('page', String(next));
      return nextParams;
    });
  }

  return (
    <>
      <FilterBar
        key={JSON.stringify(filters)}
        reasons={reasons}
        initial={filters}
        urlRangeError={request.kind === 'invalidRange' ? request.message : null}
        onSearch={(values) => setSearch(changeFilters(search, values))}
      />
      {request.kind === 'ready' && (
        <ReportList
          params={Object.fromEntries(request.params)}
          page={query.page}
          onPage={changePage}
        />
      )}
    </>
  );
}

export function AdminReportsPage() {
  const reasons = useCodes('REPORT_REASON');
  return (
    <Page>
      <PageHeader title="신고 목록" />
      {reasons.isPending && <SkeletonRows />}
      {reasons.isError && (
        <AreaError error={reasons.error} onRetry={() => void reasons.refetch()} />
      )}
      {reasons.isSuccess && <Reports reasons={reasons.data} />}
    </Page>
  );
}
