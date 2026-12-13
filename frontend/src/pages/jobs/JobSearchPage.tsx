import { useState, type FormEvent } from 'react';
import { flushSync } from 'react-dom';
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
import { LINK, TRANSITION, fieldClass } from '../../components/styles';
import { formatRating, formatWon } from '../../lib/format';
import { JOB_STATUS, gradeBadge } from '../../lib/labels';
import {
  changeFilters,
  parseListQuery,
  toApiRequest,
  type ListQuery,
  type ListSchema,
} from '../../lib/listParams';
import { LIMITS } from '../../lib/limits';
import { useForm } from '../../lib/useForm';
import { dateRangeRule, minWageRule, validate, type Rules } from '../../lib/validation';
import {
  CODE_LABELS,
  SCOPED_TYPES,
  SEARCH_SCOPES,
  chipsOf,
  queryChangesOf,
  type CodeKey,
  type Chip,
  type FilterValues,
  type LoadedCodes,
} from './jobSearchFilters';

const SORTS = [
  { value: 'latest', label: '최신순' },
  { value: 'wageDesc', label: '일당 높은순' },
  { value: 'workDateAsc', label: '작업일 빠른순' },
] as const;

const DEFAULT_SORT = 'latest';

type CodeFilter = { key: CodeKey; group: CodeGroup };

const CODE_FILTERS: readonly CodeFilter[] = [
  { key: 'regionCode', group: 'REGION' },
  { key: 'cropCode', group: 'CROP' },
  { key: 'workTypeCode', group: 'WORK_TYPE' },
];

const CONDITIONS_ID = 'job-search-conditions';

const FILTER_RULES: Rules<FilterValues> = { minWage: [minWageRule] };

function listSchema(codes: LoadedCodes): ListSchema {
  const oneOf = (options: CodeOption[]) =>
    ({ kind: 'oneOf', values: options.map((option) => option.code) }) as const;
  return {
    fields: {
      keyword: { kind: 'text', max: LIMITS.KEYWORD_MAX },
      searchType: { kind: 'oneOf', values: SCOPED_TYPES },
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
    keyword: value('keyword'),
    searchType: query.values.searchType ?? 'all',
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
  chips: readonly Chip[];
  expanded: boolean;
  urlRangeError: string | null;
  onToggle: () => void;
  onReveal: () => void;
  onSearch: (values: FilterValues) => void;
  onRemoveChip: (chip: Chip) => void;
  onReset: () => void;
};

function FilterBar({
  codes,
  initial,
  chips,
  expanded,
  urlRangeError,
  onToggle,
  onReveal,
  onSearch,
  onRemoveChip,
  onReset,
}: FilterBarProps) {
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
    if (Object.keys(validate(form.values, FILTER_RULES)).length > 0) {
      flushSync(onReveal);
    }
    if (!form.validateForSubmit(event.currentTarget)) {
      return;
    }
    const message = dateRangeRule(form.values.dateFrom, form.values.dateTo);
    setRangeError(message);
    if (message === null) {
      onSearch(form.values);
    } else {
      onReveal();
    }
  }

  return (
    <div className="sticky top-20 z-20 flex flex-wrap items-center gap-2 rounded-3xl bg-surface px-5 py-4">
      <form noValidate onSubmit={submit} className="flex w-full flex-col gap-3">
        <div className="flex flex-wrap items-end gap-2">
          <select
            aria-label="검색 범위"
            name="searchType"
            className={`${fieldClass(false)} h-12 w-32 pr-10`}
            value={form.values.searchType}
            onChange={(event) => form.change('searchType', event.target.value)}
          >
            {SEARCH_SCOPES.map((scope) => (
              <option key={scope.value} value={scope.value}>
                {scope.label}
              </option>
            ))}
          </select>
          <Input
            label="검색어"
            name="keyword"
            type="search"
            maxLength={LIMITS.KEYWORD_MAX}
            className="min-w-48 flex-1"
            value={form.values.keyword}
            onChange={(event) => form.change('keyword', event.target.value)}
          />
          <Button type="submit">검색</Button>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Button
            variant="secondary"
            aria-expanded={expanded}
            aria-controls={CONDITIONS_ID}
            onClick={onToggle}
          >
            조건 검색{' '}
            {chips.length > 0 && <span className="ml-2 tabular-nums">{chips.length}</span>}
          </Button>
          <ul className="flex flex-wrap items-center gap-2">
            {chips.map((chip) => (
              <li
                key={chip.text}
                className="flex items-center gap-1 rounded-xl bg-tint py-1 pl-3 pr-1 text-sm text-text"
              >
                <span>{chip.text}</span>
                <button
                  type="button"
                  aria-label={`${chip.text} 조건 지우기`}
                  onClick={() => onRemoveChip(chip)}
                  className="rounded-xl px-2 hover:bg-tint-strong focus-visible:ring-2 focus-visible:ring-accent"
                >
                  x
                </button>
              </li>
            ))}
          </ul>
          <Button variant="secondary" onClick={reset}>
            초기화
          </Button>
        </div>
        <div id={CONDITIONS_ID} hidden={!expanded}>
          <div className="flex flex-wrap items-start gap-2">
            {CODE_FILTERS.map((filter) => (
              <Select
                key={filter.key}
                label={CODE_LABELS[filter.key]}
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
            <Button type="submit" className="self-end">
              적용
            </Button>
          </div>
        </div>
      </form>
    </div>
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
  widenTo,
  onPage,
  onReset,
}: {
  params: JobSearchParams;
  page: number;
  widenTo: string | null;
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
      >
        {widenTo !== null && (
          <Link to={widenTo} className={`ml-4 ${LINK}`}>
            전체 범위에서 찾기
          </Link>
        )}
      </EmptyState>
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
  const chips = chipsOf(query.values, codes);
  const [resetCount, setResetCount] = useState(0);
  const urlRangeError = request.kind === 'invalidRange' ? request.message : null;
  const [open, setOpen] = useState(urlRangeError !== null);
  const [seenRangeError, setSeenRangeError] = useState(urlRangeError);
  if (urlRangeError !== seenRangeError) {
    setSeenRangeError(urlRangeError);
    if (urlRangeError !== null) {
      setOpen(true);
    }
  }
  const widens = query.values.keyword !== undefined && query.values.searchType !== undefined;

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
        chips={chips}
        expanded={open}
        urlRangeError={urlRangeError}
        onToggle={() => setOpen((current) => !current)}
        onReveal={() => setOpen(true)}
        onSearch={(values) => setSearch(changeFilters(search, queryChangesOf(values)))}
        onRemoveChip={(chip) =>
          setSearch(changeFilters(search, Object.fromEntries(chip.keys.map((key) => [key, null]))))
        }
        onReset={() => {
          setOpen(false);
          setSearch(new URLSearchParams());
        }}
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
            widenTo={widens ? `/jobs?${changeFilters(search, { searchType: null })}` : null}
            onPage={changePage}
            onReset={() => {
              setOpen(false);
              setResetCount((count) => count + 1);
            }}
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
