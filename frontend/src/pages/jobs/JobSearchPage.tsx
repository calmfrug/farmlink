import { useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useCodes, type CodeGroup, type CodeOption } from '../../api/hooks/useCodes';
import { useJobSearch, type JobCard, type JobSearchParams } from '../../api/hooks/useJobs';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { TRANSITION } from '../../components/styles';
import { GlassBar } from '../../components/ui/glass/GlassBar';
import { formatRating, formatWon } from '../../lib/format';
import { JOB_STATUS, gradeBadge } from '../../lib/labels';
import {
  changeFilters,
  parseListQuery,
  toApiRequest,
  type ListQuery,
  type ListSchema,
} from '../../lib/listParams';
import { useForm } from '../../lib/useForm';
import { dateRangeRule, minWageRule, type Rules } from '../../lib/validation';

const SORTS = [
  { value: 'latest', label: '최신순' },
  { value: 'wageDesc', label: '일당 높은순' },
  { value: 'workDateAsc', label: '작업일 빠른순' },
] as const;

const DEFAULT_SORT = 'latest';

type CodeKey = 'regionCode' | 'cropCode' | 'workTypeCode';
type CodeFilter = { key: CodeKey; group: CodeGroup; label: string };
type LoadedCodes = Record<CodeKey, CodeOption[]>;

const CODE_FILTERS: readonly CodeFilter[] = [
  { key: 'regionCode', group: 'REGION', label: '지역' },
  { key: 'cropCode', group: 'CROP', label: '작물' },
  { key: 'workTypeCode', group: 'WORK_TYPE', label: '작업 종류' },
];

type FilterValues = Record<CodeKey | 'dateFrom' | 'dateTo' | 'minWage', string>;

const FILTER_RULES: Rules<FilterValues> = { minWage: [minWageRule] };

function listSchema(codes: LoadedCodes): ListSchema {
  const oneOf = (options: CodeOption[]) =>
    ({ kind: 'oneOf', values: options.map((option) => option.code) }) as const;
  return {
    fields: {
      regionCode: oneOf(codes.regionCode),
      cropCode: oneOf(codes.cropCode),
      workTypeCode: oneOf(codes.workTypeCode),
      dateFrom: { kind: 'date' },
      dateTo: { kind: 'date' },
      minWage: { kind: 'nonNegativeInt' },
      sort: { kind: 'oneOf', values: SORTS.map((sort) => sort.value) },
    },
    ranges: [['dateFrom', 'dateTo']],
  };
}

function filterValuesOf(query: ListQuery): FilterValues {
  const value = (key: keyof FilterValues) => query.values[key] ?? '';
  return {
    regionCode: value('regionCode'),
    cropCode: value('cropCode'),
    workTypeCode: value('workTypeCode'),
    dateFrom: value('dateFrom'),
    dateTo: value('dateTo'),
    minWage: value('minWage'),
  };
}

function useLoadedCodes() {
  const region = useCodes('REGION');
  const crop = useCodes('CROP');
  const workType = useCodes('WORK_TYPE');
  const queries = [region, crop, workType];
  const failed = queries.find((query) => query.isError);
  if (failed !== undefined) {
    return { status: 'error', error: failed.error, retry: () => void failed.refetch() } as const;
  }
  if (region.data === undefined || crop.data === undefined || workType.data === undefined) {
    return { status: 'loading' } as const;
  }
  const codes: LoadedCodes = {
    regionCode: region.data,
    cropCode: crop.data,
    workTypeCode: workType.data,
  };
  return { status: 'ready', codes } as const;
}

type FilterBarProps = {
  codes: LoadedCodes;
  initial: FilterValues;
  urlRangeError: string | null;
  onSearch: (values: FilterValues) => void;
  onReset: () => void;
};

function FilterBar({ codes, initial, urlRangeError, onSearch, onReset }: FilterBarProps) {
  const form = useForm(initial, FILTER_RULES);
  const [rangeError, setRangeError] = useState(urlRangeError);

  function changeDate(key: 'dateFrom' | 'dateTo', value: string): void {
    form.change(key, value);
    setRangeError(null);
  }

  function reset(): void {
    form.reset();
    setRangeError(null);
    onReset();
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    if (!form.validateForSubmit(event.currentTarget)) {
      return;
    }
    const message = dateRangeRule(form.values.dateFrom, form.values.dateTo);
    setRangeError(message);
    if (message === null) {
      onSearch(form.values);
    }
  }

  return (
    <GlassBar variant="filter">
      <form noValidate onSubmit={submit} className="flex w-full flex-wrap items-start gap-2">
        {CODE_FILTERS.map((filter) => (
          <Select
            key={filter.key}
            label={filter.label}
            name={filter.key}
            className="w-40"
            value={form.values[filter.key]}
            onChange={(event) => form.change(filter.key, event.target.value)}
          >
            <option value="">전체</option>
            {codes[filter.key].map((option) => (
              <option key={option.code} value={option.code}>
                {option.codeName}
              </option>
            ))}
          </Select>
        ))}
        <Input
          label="작업일 시작"
          name="dateFrom"
          type="date"
          className="w-44"
          value={form.values.dateFrom}
          onChange={(event) => changeDate('dateFrom', event.target.value)}
        />
        <Input
          label="작업일 종료"
          name="dateTo"
          type="date"
          className="w-44"
          value={form.values.dateTo}
          onChange={(event) => changeDate('dateTo', event.target.value)}
          error={rangeError}
        />
        <Input
          label="최소 일당"
          name="minWage"
          inputMode="numeric"
          className="w-40"
          value={form.values.minWage}
          onChange={(event) => form.change('minWage', event.target.value)}
          onBlur={() => form.blur('minWage')}
          error={form.errors.minWage}
        />
        <div className="flex gap-2 self-end">
          <Button type="submit">검색</Button>
          <Button variant="secondary" onClick={reset}>
            초기화
          </Button>
        </div>
      </form>
    </GlassBar>
  );
}

function workDaysOf(job: JobCard): string {
  const first = job.firstWorkDate ?? '-';
  const count = job.workDayCount ?? 1;
  return count >= 2 ? `${first} 외 ${count - 1}일` : first;
}

function JobCardItem({ job }: { job: JobCard }) {
  return (
    <li
      className={`relative flex gap-4 rounded-3xl bg-surface p-6 hover:bg-surface-hover ${TRANSITION}`}
    >
      {typeof job.thumbnailFileId === 'number' && (
        <img
          src={`/api/files/${job.thumbnailFileId}`}
          alt={`${job.title ?? '공고'} 사진`}
          className="h-20 w-20 shrink-0 rounded-xl object-cover"
        />
      )}
      <div className="flex min-w-0 flex-1 flex-col gap-2">
        <div className="flex items-start justify-between gap-2">
          <h2 className="text-lg font-semibold text-text">
            <Link
              to={`/jobs/${job.id}`}
              className="rounded-xl after:absolute after:inset-0 focus-visible:ring-2 focus-visible:ring-accent"
            >
              {job.title}
            </Link>
          </h2>
          <Badge {...JOB_STATUS[job.status]} />
        </div>
        <p className="flex flex-wrap gap-x-2 text-sm text-text-sub">
          <span>{job.regionName ?? '-'}</span>
          <span aria-hidden="true">|</span>
          <span>{job.cropName ?? '-'}</span>
          <span aria-hidden="true">|</span>
          <span>{job.workTypeName ?? '-'}</span>
          <span aria-hidden="true">|</span>
          <span>{workDaysOf(job)}</span>
        </p>
        <p className="flex flex-wrap items-center gap-x-2 text-sm text-text">
          <span>일당 {formatWon(job.dailyWage ?? 0)}</span>
          <span aria-hidden="true">|</span>
          <span className="tabular-nums">
            남은 {job.remainingHeadcount ?? 0} / {job.headcount ?? 0}명
          </span>
          <span aria-hidden="true">|</span>
          <span>구인자 {job.posterName ?? '-'}</span>
          <Badge {...gradeBadge(job.posterGradeCode)} />
          <span>★{formatRating(job.posterAvgRating)}</span>
        </p>
      </div>
    </li>
  );
}

function JobResults({
  params,
  page,
  onPage,
  onReset,
}: {
  params: JobSearchParams;
  page: number;
  onPage: (page: number) => void;
  onReset: () => void;
}) {
  const jobs = useJobSearch(params);
  if (jobs.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (jobs.isError) {
    return <AreaError error={jobs.error} onRetry={() => void jobs.refetch()} />;
  }
  if (jobs.data.totalElements === 0) {
    return (
      <EmptyState
        message="조건에 맞는 공고가 없습니다. 조건을 바꿔 보세요."
        link={{ to: '/jobs', label: '초기화', onClick: onReset }}
      />
    );
  }
  return (
    <div className="flex flex-col gap-4">
      <p className="text-right text-sm text-text-sub tabular-nums">
        총 {jobs.data.totalElements.toLocaleString('ko-KR')}건
      </p>
      <ul className="flex flex-col gap-4">
        {jobs.data.content.map((job) => (
          <JobCardItem key={job.id} job={job} />
        ))}
      </ul>
      <div className="flex justify-center">
        <Pagination page={page} totalPages={jobs.data.totalPages} onChange={onPage} />
      </div>
    </div>
  );
}

function JobSearch({ codes }: { codes: LoadedCodes }) {
  const [search, setSearch] = useSearchParams();
  const schema = listSchema(codes);
  const query = parseListQuery(search, schema);
  const request = toApiRequest(query, schema);
  const filters = filterValuesOf(query);
  const [resetCount, setResetCount] = useState(0);

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <>
      <FilterBar
        key={`${resetCount} ${JSON.stringify(filters)}`}
        codes={codes}
        initial={filters}
        urlRangeError={request.kind === 'invalidRange' ? request.message : null}
        onSearch={(values) => setSearch(changeFilters(search, values))}
        onReset={() => setSearch(new URLSearchParams())}
      />
      <section aria-label="공고 목록" className="flex flex-col gap-4">
        <Select
          label="정렬"
          name="sort"
          className="w-48"
          value={query.values.sort ?? DEFAULT_SORT}
          onChange={(event) => setSearch(changeFilters(search, { sort: event.target.value }))}
        >
          {SORTS.map((sort) => (
            <option key={sort.value} value={sort.value}>
              {sort.label}
            </option>
          ))}
        </Select>
        {request.kind === 'ready' && (
          <JobResults
            params={Object.fromEntries(request.params)}
            page={query.page}
            onPage={changePage}
            onReset={() => setResetCount((count) => count + 1)}
          />
        )}
      </section>
    </>
  );
}

export function JobSearchPage() {
  const codes = useLoadedCodes();
  return (
    <div className="flex flex-col gap-6 pb-10 pt-10">
      <h1 className="text-2xl font-bold tracking-tight text-text">공고 검색</h1>
      {codes.status === 'loading' && <SkeletonRows />}
      {codes.status === 'error' && <AreaError error={codes.error} onRetry={codes.retry} />}
      {codes.status === 'ready' && <JobSearch codes={codes.codes} />}
    </div>
  );
}
