import { useState, type FormEvent } from 'react';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Banner } from '@astryxdesign/core/Banner';
import { HStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { Section } from '@astryxdesign/core/Section';
import { TableRow } from '@astryxdesign/core/Table';
import { MetadataList, MetadataListItem } from '@astryxdesign/core/MetadataList';
import { Text } from '@astryxdesign/core/Text';
import { useSearchParams } from 'react-router-dom';
import { useBatchExecutions } from '../../api/hooks/useAdminBatch';
import { useStats, type StatsRow } from '../../api/hooks/useAdminStats';
import { useCodes, type CodeOption } from '../../api/hooks/useCodes';
import { ApiError } from '../../api/client';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { FieldAction } from '../../components/Field';
import { DownloadButton } from '../../components/DownloadButton';
import { EmptyState } from '../../components/EmptyState';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { todayKst } from '../../lib/date';
import { isTooManyRows, showsInForm } from '../../lib/errors';
import { formatWon } from '../../lib/format';
import { changeFilters, parseListQuery, type ListSchema } from '../../lib/listParams';
import { dateRangeRule, periodRule } from '../../lib/validation';

const COLUMNS = [
  '월',
  '지역',
  { label: '공고 수', align: 'end' },
  { label: '모집 인원', align: 'end' },
  { label: '수락 인원', align: 'end' },
  { label: '매칭률', align: 'end' },
  { label: '지원 수', align: 'end' },
  { label: '정산 금액', align: 'end' },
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
  serverErrors: PeriodErrors;
  onSearch: (values: Period) => void;
};

function FilterBar({ regions, initial, highlighted, serverErrors, onSearch }: FilterBarProps) {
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
    >
      <Section variant={highlighted ? 'muted' : 'transparent'} padding={highlighted ? 2 : 0}>
        <PagePanel label="검색 조건">
          <HStack gap={3} align="start" wrap="wrap">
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
            <Select
              label="지역"
              name="regionCode"
              size="medium"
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
            <FieldAction>
              <Button type="submit">검색</Button>
            </FieldAction>
          </HStack>
        </PagePanel>
      </Section>
    </form>
  );
}

function StatsRowView({ row }: { row: StatsRow }) {
  return (
    <TableRow>
      <Td>{row.month}</Td>
      <Td>{row.regionName}</Td>
      <Td align="end">{row.postedCount}</Td>
      <Td align="end">{row.headcountSum}</Td>
      <Td align="end">{row.acceptedCount}</Td>
      <Td align="end">{`${row.matchRate.toFixed(1)}%`}</Td>
      <Td align="end">{row.applicationCount}</Td>
      <Td align="end">{formatWon(row.settlementAmount)}</Td>
    </TableRow>
  );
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
  const isMobile = useMediaQuery('(max-width: 820px)');
  const totals = periodTotals(rows);
  const items: readonly (readonly [string, string])[] = [
    ['공고 수', String(totals.postedCount)],
    ['매칭률', `${totals.matchRate.toFixed(1)}%`],
    ['지원 수', String(totals.applicationCount)],
    ['정산 금액', formatWon(totals.settlementAmount)],
  ];
  return (
    <PagePanel title="기간 합계">
      <MetadataList columns={isMobile ? 2 : 4} label={{ position: 'top' }}>
        {items.map(([label, value]) => (
          <MetadataListItem key={label} label={label}>
            <Text size="lg" weight="bold" hasTabularNumbers>
              {value}
            </Text>
          </MetadataListItem>
        ))}
      </MetadataList>
    </PagePanel>
  );
}

function StatsTable({ stats }: { stats: ReturnType<typeof useStats> }) {
  if (stats.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (stats.isError) {
    const { from, to } = periodErrorsOf(stats.error);
    if (from !== null || to !== null) {
      return null;
    }
    return showsInForm(stats.error) ? (
      <FormErrorBox message="입력값을 확인해 주세요." />
    ) : (
      <AreaError error={stats.error} onRetry={() => void stats.refetch()} />
    );
  }
  if (stats.data.length === 0) {
    return <EmptyState message="기간에 맞는 통계가 없어요." />;
  }
  return (
    <>
      {stats.data.length > 1 && <PeriodTotalCard rows={stats.data} />}
      <Table columns={COLUMNS}>
        {stats.data.map((row) => (
          <StatsRowView key={`${row.month}/${row.regionCode}`} row={row} />
        ))}
      </Table>
    </>
  );
}

function Dashboard({ regions }: { regions: readonly CodeOption[] }) {
  const [search, setSearch] = useSearchParams();
  const [highlightedFor, setHighlightedFor] = useState<string | null>(null);
  const period = periodOf(search, regions);
  const statsParams = withRegion(period);
  const statsInvalid = periodRule(period.from, period.to) !== null;
  const settlementInvalid = dateRangeRule(period.from, period.to) !== null;
  const stats = useStats(statsParams, !statsInvalid);
  const batchExecutions = useBatchExecutions({ page: '0', size: '1' });
  const latestBatch = batchExecutions.isSuccess ? batchExecutions.data.content[0] : undefined;
  const failedBatch = latestBatch?.status === 'FAILED' ? latestBatch : undefined;

  return (
    <>
      <PageHeader
        title="대시보드"
        action={
          <HStack gap={2}>
            <DownloadButton
              label="통계 엑셀"
              request={{ path: '/api/admin/stats/excel', params: statsParams }}
              disabled={statsInvalid}
              onStart={() => setHighlightedFor(null)}
              onError={(error) =>
                setHighlightedFor(isTooManyRows(error) ? search.toString() : null)
              }
            />
            <DownloadButton
              label="정산 엑셀"
              request={{
                path: '/api/admin/settlements/excel',
                params: { from: period.from, to: period.to },
              }}
              disabled={settlementInvalid}
              onStart={() => setHighlightedFor(null)}
              onError={(error) =>
                setHighlightedFor(isTooManyRows(error) ? search.toString() : null)
              }
            />
          </HStack>
        }
      />
      {failedBatch !== undefined && (
        <Banner
          status="warning"
          title={`${failedBatch.targetDate} 일 배치가 실패했어요. 배치 화면에서 실패한 단계를 확인해 주세요.`}
          endContent={<Link href="/admin/batch">배치 보기</Link>}
        />
      )}
      <FilterBar
        key={JSON.stringify(period)}
        regions={regions}
        initial={period}
        highlighted={highlightedFor === search.toString()}
        serverErrors={periodErrorsOf(stats.error)}
        onSearch={(values) => {
          setHighlightedFor(null);
          setSearch(changeFilters(search, values));
        }}
      />
      {!statsInvalid && <StatsTable stats={stats} />}
    </>
  );
}

export function AdminDashboardPage() {
  const regions = useCodes('REGION');
  return (
    <Page>
      {!regions.isSuccess && <PageHeader title="대시보드" />}
      {regions.isPending && <SkeletonRows />}
      {regions.isError && (
        <AreaError error={regions.error} onRetry={() => void regions.refetch()} />
      )}
      {regions.isSuccess && <Dashboard regions={regions.data} />}
    </Page>
  );
}
