import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useBatchFailedDates } from '../../api/hooks/useAdminBatch';
import type { QueryValues } from '../../api/paths';
import { useStats, type StatsRow } from '../../api/hooks/useAdminStats';
import { useCodeFilter, type CodeFilter } from '../../api/hooks/useCodes';
import { ApiError } from '../../api/client';
import { AdminFilter } from '../../components/AdminFilter';
import { AdminPage } from '../../components/AdminPage';
import { Actions } from '../../components/AskBox';
import { Card } from '../../components/Card';
import { CodeFilterError, CodeFilterSelect } from '../../components/CodeFilter';
import { DataTable } from '../../components/DataTable';
import { DownloadButton } from '../../components/DownloadButton';
import { EmptyState } from '../../components/EmptyState';
import { FactList } from '../../components/FactList';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { Notice } from '../../components/Notice';
import { QueryArea } from '../../components/QueryArea';
import { SkeletonRows } from '../../components/Skeleton';
import { todayKst } from '../../lib/date';
import { isTooManyRows, showsInForm } from '../../lib/errors';
import { formatWon } from '../../lib/format';
import { changeFilters, codeValuesOf, parseListQuery, type ListSchema } from '../../lib/listParams';
import { dateRangeRule, periodRule } from '../../lib/validation';
import { PendingWork } from './PendingWork';

const COLUMNS = [
  '월',
  '지역',
  { label: '공고 수', kind: 'number' },
  { label: '모집 인원', kind: 'number' },
  { label: '수락 인원', kind: 'number' },
  { label: '매칭률', kind: 'number' },
  { label: '지원 수', kind: 'number' },
  { label: '정산 금액', kind: 'number' },
] as const;

type Period = { from: string; to: string; regionCode: string };

type PeriodErrors = { from: string | null; to: string | null };

function periodErrorsOf(error: unknown): PeriodErrors {
  const errors: PeriodErrors = { from: null, to: null };
  if (!(error instanceof ApiError) || error.code !== 'INVALID_INPUT') {
    return errors;
  }
  for (const { field, message } of error.fieldErrors) {
    if ((field === 'from' || field === 'to') && errors[field] === null) {
      errors[field] = message;
    }
  }
  return errors;
}

function listSchema(regions: CodeFilter): ListSchema<'/api/admin/stats'> {
  return {
    fields: {
      from: { kind: 'date' },
      to: { kind: 'date' },
      regionCode: { kind: 'oneOf', values: codeValuesOf(regions.options) },
    },
  };
}

function periodOf(search: URLSearchParams, regions: CodeFilter): Period {
  const { values } = parseListQuery(search, listSchema(regions));
  const today = todayKst();
  return {
    from: values.from ?? `${today.slice(0, 8)}01`,
    to: values.to ?? today,
    regionCode: values.regionCode ?? '',
  };
}

function withRegion(period: Period): QueryValues<'/api/admin/stats'> {
  const { regionCode, ...range } = period;
  return regionCode === '' ? range : { ...range, regionCode };
}

type FilterBarProps = {
  regions: CodeFilter;
  initial: Period;
  highlighted: boolean;
  serverErrors: PeriodErrors;
  onClearRegion: () => void;
  onSearch: (values: Period) => void;
};

function FilterBar({
  regions,
  initial,
  highlighted,
  serverErrors,
  onClearRegion,
  onSearch,
}: FilterBarProps) {
  const [values, setValues] = useState(initial);
  const [rangeError, setRangeError] = useState(periodRule(initial.from, initial.to));

  function change(key: keyof Period, value: string): void {
    setValues({ ...values, [key]: value });
    setRangeError(null);
  }

  function submit(): void {
    setRangeError(periodRule(values.from, values.to));
    onSearch(values);
  }

  return (
    <AdminFilter
      label="통계 검색"
      highlighted={highlighted}
      onSubmit={submit}
      note={
        <CodeFilterError
          filters={[
            {
              label: '지역',
              filter: regions,
              appliedCount: initial.regionCode === '' ? 0 : 1,
              onClear: onClearRegion,
            },
          ]}
        />
      }
    >
      <Input
        label="시작일"
        name="from"
        type="date"
        size="medium"
        value={values.from}
        onChange={(event) => change('from', event.target.value)}
        error={serverErrors.from}
      />
      <Input
        label="종료일"
        name="to"
        type="date"
        size="medium"
        value={values.to}
        onChange={(event) => change('to', event.target.value)}
        error={rangeError ?? serverErrors.to}
      />
      <CodeFilterSelect
        label="지역"
        name="regionCode"
        filter={regions}
        value={values.regionCode}
        onChange={(value) => change('regionCode', value)}
      />
    </AdminFilter>
  );
}

function cellsOf(row: StatsRow) {
  return [
    row.month,
    row.regionName,
    row.postedCount,
    row.headcountSum,
    row.acceptedCount,
    `${row.matchRate.toFixed(1)}%`,
    row.applicationCount,
    formatWon(row.settlementAmount),
  ];
}

type PeriodTotals = {
  postedCount: number;
  matchRate: number;
  applicationCount: number;
  settlementAmount: number;
};

function periodTotals(rows: readonly StatsRow[]): PeriodTotals {
  const sums = rows.reduce(
    (acc, row) => ({
      postedCount: acc.postedCount + row.postedCount,
      headcountSum: acc.headcountSum + row.headcountSum,
      acceptedCount: acc.acceptedCount + row.acceptedCount,
      applicationCount: acc.applicationCount + row.applicationCount,
      settlementAmount: acc.settlementAmount + row.settlementAmount,
    }),
    {
      postedCount: 0,
      headcountSum: 0,
      acceptedCount: 0,
      applicationCount: 0,
      settlementAmount: 0,
    },
  );
  return {
    postedCount: sums.postedCount,
    matchRate:
      sums.headcountSum === 0
        ? 0
        : Math.round((sums.acceptedCount * 1000) / sums.headcountSum) / 10,
    applicationCount: sums.applicationCount,
    settlementAmount: sums.settlementAmount,
  };
}

function PeriodTotalCard({ rows }: { rows: readonly StatsRow[] }) {
  const totals = periodTotals(rows);
  return (
    <Card title="기간 합계">
      <FactList
        layout="totals"
        items={[
          ['공고 수', totals.postedCount],
          ['매칭률', `${totals.matchRate.toFixed(1)}%`],
          ['지원 수', totals.applicationCount],
          ['정산 금액', formatWon(totals.settlementAmount)],
        ]}
      />
    </Card>
  );
}

function StatsTable({ stats }: { stats: ReturnType<typeof useStats> }) {
  if (stats.isLoadingError) {
    const { from, to } = periodErrorsOf(stats.error);
    if (from !== null || to !== null) {
      return null;
    }
    if (showsInForm(stats.error)) {
      return <FormErrorBox message="입력값을 확인해 주세요." />;
    }
  }
  return (
    <QueryArea query={stats} rows={5}>
      {(rows) =>
        rows.length === 0 ? (
          <EmptyState message="기간에 맞는 통계가 없어요." />
        ) : (
          <>
            {rows.length > 1 && <PeriodTotalCard rows={rows} />}
            <DataTable
              caption="지역별 통계"
              columns={COLUMNS}
              rows={rows.map((row) => ({
                key: `${row.month}/${row.regionCode}`,
                cells: cellsOf(row),
              }))}
            />
          </>
        )
      }
    </QueryArea>
  );
}

function Dashboard({ regions }: { regions: CodeFilter }) {
  const [search, setSearch] = useSearchParams();
  const [highlightedFor, setHighlightedFor] = useState<string | null>(null);
  const period = periodOf(search, regions);
  const statsParams = withRegion(period);
  const statsInvalid = periodRule(period.from, period.to) !== null;
  const settlementInvalid = dateRangeRule(period.from, period.to) !== null;
  const stats = useStats(statsParams, !statsInvalid);
  const failedDates = useBatchFailedDates().data?.targetDates ?? [];

  const showFailure = (error: unknown) =>
    setHighlightedFor(isTooManyRows(error) ? search.toString() : null);

  return (
    <AdminPage title="대시보드">
      {failedDates.length > 0 && (
        <Notice tone="danger">
          {`${failedDates.join(', ')} 일 배치가 실패했어요. 배치 화면에서 실패한 단계를 확인해 주세요. `}
          <Link to="/admin/batch">배치 보기</Link>
        </Notice>
      )}
      <PendingWork />
      <header className="admin-section-head">
        <h2>{`${period.from}부터 ${period.to}까지`}</h2>
        <Actions>
          <DownloadButton
            label="통계 엑셀"
            request={{ path: '/api/admin/stats/excel', params: statsParams }}
            disabled={statsInvalid}
            onStart={() => setHighlightedFor(null)}
            onError={showFailure}
          />
          <DownloadButton
            label="정산 엑셀"
            request={{
              path: '/api/admin/settlements/excel',
              params: { from: period.from, to: period.to },
            }}
            disabled={settlementInvalid}
            onStart={() => setHighlightedFor(null)}
            onError={showFailure}
          />
        </Actions>
      </header>
      <FilterBar
        key={JSON.stringify(period)}
        regions={regions}
        initial={period}
        highlighted={highlightedFor === search.toString()}
        serverErrors={periodErrorsOf(stats.error)}
        onClearRegion={() => setSearch(changeFilters(search, { regionCode: null }))}
        onSearch={(values) => {
          setHighlightedFor(null);
          setSearch(changeFilters(search, values));
        }}
      />
      {!statsInvalid && <StatsTable stats={stats} />}
    </AdminPage>
  );
}

export function AdminDashboardPage() {
  const regions = useCodeFilter('REGION');
  return regions.isLoading ? (
    <AdminPage title="대시보드">
      <SkeletonRows />
    </AdminPage>
  ) : (
    <Dashboard regions={regions} />
  );
}
