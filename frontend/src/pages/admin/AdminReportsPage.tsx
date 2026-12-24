import { Link } from '@astryxdesign/core/Link';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { useState, type FormEvent } from 'react';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { useSearchParams } from 'react-router-dom';
import { useAdminReports, type ReportRow } from '../../api/hooks/useAdminReports';
import { useCodeFilter, type CodeFilter } from '../../api/hooks/useCodes';
import { QueryArea } from '../../components/QueryArea';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { CodeFilterError, CodeFilterSelect } from '../../components/CodeFilter';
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
  codeValuesOf,
  parseListQuery,
  toApiRequest,
  type ListQuery,
  type ListSchema,
} from '../../lib/listParams';
import { periodRule } from '../../lib/validation';

const COLUMNS = ['번호', '피신고자', '사유 유형', '공고·구직 글', '상태', '접수일'] as const;

type FilterValues = { status: string; reasonType: string; from: string; to: string };

function listSchema(reasons: CodeFilter): ListSchema {
  return {
    fields: {
      status: { kind: 'oneOf', values: Object.keys(REPORT_STATUS) },
      reasonType: { kind: 'oneOf', values: codeValuesOf(reasons.options) },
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
  reasons: CodeFilter;
  initial: FilterValues;
  urlRangeError: string | null;
  onClearReason: () => void;
  onSearch: (values: FilterValues) => void;
};

function FilterBar({ reasons, initial, urlRangeError, onClearReason, onSearch }: FilterBarProps) {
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
          <CodeFilterSelect
            label="사유 유형"
            name="reasonType"
            filter={reasons}
            value={values.reasonType}
            onChange={(value) => change('reasonType', value)}
          />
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
        <CodeFilterError
          filters={[
            {
              label: '사유 유형',
              filter: reasons,
              appliedCount: initial.reasonType === '' ? 0 : 1,
              onClear: onClearReason,
            },
          ]}
        />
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
  return (
    <QueryArea query={reports} rows={5}>
      {(data) => {
        if (data.totalElements === 0) {
          return <EmptyState message="조건에 맞는 신고가 없어요." />;
        }
        return (
          <ListBusy busy={reports.isPlaceholderData}>
            <VStack gap={4}>
              <Table columns={COLUMNS}>
                {data.content.map((report) => (
                  <ReportRowView key={report.id} report={report} />
                ))}
              </Table>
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

function Reports({ reasons }: { reasons: CodeFilter }) {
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
        onClearReason={() => setSearch(changeFilters(search, { reasonType: null }))}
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
  const reasons = useCodeFilter('REPORT_REASON');
  return (
    <Page>
      <PageHeader title="신고 목록" />
      {reasons.isLoading ? <SkeletonRows /> : <Reports reasons={reasons} />}
    </Page>
  );
}
