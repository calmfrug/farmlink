import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useAdminReports, type ReportRow } from '../../api/hooks/useAdminReports';
import type { QueryValues } from '../../api/paths';
import { useCodeFilter, type CodeFilter } from '../../api/hooks/useCodes';
import { AdminFilter } from '../../components/AdminFilter';
import { AdminList } from '../../components/AdminList';
import { AdminPage } from '../../components/AdminPage';
import { Chips } from '../../components/Chips';
import { CodeFilterError, CodeFilterSelect } from '../../components/CodeFilter';
import { DataTable } from '../../components/DataTable';
import { Input } from '../../components/Input';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusTag } from '../../components/StatusTag';
import { formatDateTime } from '../../lib/date';
import { filterOptions } from '../../lib/filterOptions';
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

const COLUMNS = [
  '번호',
  '사유 유형',
  '피신고자',
  { label: '신고한 글', kind: 'text' },
  '상태',
  '접수 일시',
] as const;
const STATUS_OPTIONS = filterOptions(REPORT_STATUS);

type FilterValues = { status: string; reasonType: string; from: string; to: string };

function listSchema(reasons: CodeFilter): ListSchema<'/api/admin/reports'> {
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

  function search(next: FilterValues): void {
    const message = periodRule(next.from, next.to);
    setRangeError(message);
    if (message === null) {
      onSearch(next);
    }
  }

  return (
    <AdminFilter
      label="신고 검색"
      onSubmit={() => search(values)}
      note={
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
      }
      quick={
        <Chips
          label="상태"
          options={STATUS_OPTIONS}
          value={values.status}
          onChange={(status) => search({ ...values, status })}
        />
      }
    >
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
    </AdminFilter>
  );
}

function rowOf(report: ReportRow) {
  return {
    key: report.id,
    cells: [
      <Link to={`/admin/reports/${report.id}`}>{`#${report.id}`}</Link>,
      report.reasonName,
      report.target.name,
      report.jobTitle ?? report.seekerPostTitle ?? '-',
      <StatusTag {...REPORT_STATUS[report.status]} />,
      formatDateTime(report.createdAt),
    ],
  };
}

function ReportList({ params, page }: { params: QueryValues<'/api/admin/reports'>; page: number }) {
  return (
    <AdminList query={useAdminReports(params)} empty="조건에 맞는 신고가 없어요." page={page}>
      {(reports) => <DataTable caption="신고 목록" columns={COLUMNS} rows={reports.map(rowOf)} />}
    </AdminList>
  );
}

function Reports({ reasons }: { reasons: CodeFilter }) {
  const [search, setSearch] = useSearchParams();
  const schema = listSchema(reasons);
  const query = parseListQuery(search, schema);
  const request = toApiRequest(query, schema);
  const filters = filterValuesOf(query);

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
        <ReportList params={Object.fromEntries(request.params)} page={query.page} />
      )}
    </>
  );
}

export function AdminReportsPage() {
  const reasons = useCodeFilter('REPORT_REASON');
  return (
    <AdminPage title="신고">
      {reasons.isLoading ? <SkeletonRows /> : <Reports reasons={reasons} />}
    </AdminPage>
  );
}
