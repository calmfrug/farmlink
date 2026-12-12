import { useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useStats, type StatsRow } from '../../api/hooks/useAdminStats';
import { useCodes, type CodeOption } from '../../api/hooks/useCodes';
import { ApiError } from '../../api/client';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { DownloadButton } from '../../components/DownloadButton';
import { EmptyState } from '../../components/EmptyState';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { todayKst } from '../../lib/date';
import { showsInForm } from '../../lib/errors';
import { formatWon } from '../../lib/format';
import { changeFilters, parseListQuery, type ListSchema } from '../../lib/listParams';
import { dateRangeRule, periodRule } from '../../lib/validation';

const COLUMNS = [
  '월',
  '지역',
  '공고 수',
  '모집 인원',
  '수락 인원',
  '매칭률',
  '지원 수',
  '정산 금액',
] as const;

type Period = { from: string; to: string; regionCode: string };

function listSchema(regions: readonly CodeOption[]): ListSchema {
  return {
    fields: {
      from: { kind: 'date' },
      to: { kind: 'date' },
      regionCode: { kind: 'oneOf', values: regions.map((region) => region.code) },
    },
  };
}

function periodOf(search: URLSearchParams, regions: readonly CodeOption[]): Period {
  const { values } = parseListQuery(search, listSchema(regions));
  const today = todayKst();
  return {
    from: values.from ?? `${today.slice(0, 8)}01`,
    to: values.to ?? today,
    regionCode: values.regionCode ?? '',
  };
}

function withRegion(period: Period): Record<string, string> {
  const { regionCode, ...range } = period;
  return regionCode === '' ? range : { ...range, regionCode };
}

type FilterBarProps = {
  regions: readonly CodeOption[];
  initial: Period;
  highlighted: boolean;
  onSearch: (values: Period) => void;
};

function FilterBar({ regions, initial, highlighted, onSearch }: FilterBarProps) {
  const [values, setValues] = useState(initial);
  const [rangeError, setRangeError] = useState(periodRule(initial.from, initial.to));

  function change(key: keyof Period, value: string): void {
    setValues({ ...values, [key]: value });
    setRangeError(null);
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    setRangeError(periodRule(values.from, values.to));
    onSearch(values);
  }

  return (
    <form
      aria-label="통계 검색"
      noValidate
      onSubmit={submit}
      data-highlighted={highlighted ? 'true' : undefined}
      className={`flex flex-wrap items-start gap-2 rounded-2xl ${highlighted ? 'p-2 ring-2 ring-danger' : ''}`}
    >
      <Input
        label="시작일"
        name="from"
        type="date"
        className="w-44"
        value={values.from}
        onChange={(event) => change('from', event.target.value)}
      />
      <Input
        label="종료일"
        name="to"
        type="date"
        className="w-44"
        value={values.to}
        onChange={(event) => change('to', event.target.value)}
        error={rangeError}
      />
      <Select
        label="지역"
        name="regionCode"
        className="w-40"
        value={values.regionCode}
        onChange={(event) => change('regionCode', event.target.value)}
      >
        <option value="">전체</option>
        {regions.map((region) => (
          <option key={region.code} value={region.code}>
            {region.codeName}
          </option>
        ))}
      </Select>
      <Button type="submit" className="self-end">
        검색
      </Button>
    </form>
  );
}

function StatsRowView({ row }: { row: StatsRow }) {
  return (
    <tr>
      <Td>{row.month}</Td>
      <Td>{row.regionName}</Td>
      <Td>{row.postedCount}</Td>
      <Td>{row.headcountSum}</Td>
      <Td>{row.acceptedCount}</Td>
      <Td>{`${row.matchRate.toFixed(1)}%`}</Td>
      <Td>{row.applicationCount}</Td>
      <Td>{formatWon(row.settlementAmount)}</Td>
    </tr>
  );
}

function StatsTable({ params }: { params: Record<string, string> }) {
  const stats = useStats(params);
  if (stats.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (stats.isError) {
    return showsInForm(stats.error) ? (
      <FormErrorBox message="입력값을 확인해 주세요." />
    ) : (
      <AreaError error={stats.error} onRetry={() => void stats.refetch()} />
    );
  }
  if (stats.data.length === 0) {
    return <EmptyState message="기간에 맞는 통계가 없습니다. 기간을 바꿔 보세요." />;
  }
  return (
    <Table columns={COLUMNS}>
      {stats.data.map((row) => (
        <StatsRowView key={`${row.month}/${row.regionCode}`} row={row} />
      ))}
    </Table>
  );
}

function isTooManyRows(error: unknown): boolean {
  return error instanceof ApiError && error.code === 'TOO_MANY_ROWS';
}

function Dashboard({ regions }: { regions: readonly CodeOption[] }) {
  const [search, setSearch] = useSearchParams();
  const [highlighted, setHighlighted] = useState(false);
  const period = periodOf(search, regions);
  const statsParams = withRegion(period);
  const statsInvalid = periodRule(period.from, period.to) !== null;
  const settlementInvalid = dateRangeRule(period.from, period.to) !== null;

  return (
    <>
      <FilterBar
        key={JSON.stringify(period)}
        regions={regions}
        initial={period}
        highlighted={highlighted}
        onSearch={(values) => {
          setHighlighted(false);
          setSearch(changeFilters(search, values));
        }}
      />
      <div className="flex gap-2">
        <DownloadButton
          label="통계 엑셀"
          request={{ path: '/api/admin/stats/excel', params: statsParams }}
          disabled={statsInvalid}
          onStart={() => setHighlighted(false)}
          onError={(error) => setHighlighted(isTooManyRows(error))}
        />
        <DownloadButton
          label="정산 엑셀"
          request={{
            path: '/api/admin/settlements/excel',
            params: { from: period.from, to: period.to },
          }}
          disabled={settlementInvalid}
          onStart={() => setHighlighted(false)}
          onError={(error) => setHighlighted(isTooManyRows(error))}
        />
      </div>
      {!statsInvalid && <StatsTable params={statsParams} />}
    </>
  );
}

export function AdminDashboardPage() {
  const regions = useCodes('REGION');
  return (
    <div className="flex flex-col gap-6 pb-10 pt-10">
      <h1 className="text-2xl font-bold tracking-tight text-text">대시보드</h1>
      {regions.isPending && <SkeletonRows />}
      {regions.isError && (
        <AreaError error={regions.error} onRetry={() => void regions.refetch()} />
      )}
      {regions.isSuccess && <Dashboard regions={regions.data} />}
    </div>
  );
}
