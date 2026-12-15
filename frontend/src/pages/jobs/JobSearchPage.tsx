import { Center } from '@astryxdesign/core/Center';
import { Grid, GridSpan } from '@astryxdesign/core/Grid';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { List, ListItem } from '@astryxdesign/core/List';
import { Section } from '@astryxdesign/core/Section';
import { Heading, Text } from '@astryxdesign/core/Text';
import { Thumbnail } from '@astryxdesign/core/Thumbnail';
import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import type { UseQueryResult } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { flushSync } from 'react-dom';
import { useSearchParams } from 'react-router-dom';
import { useCodes, type CodeOption } from '../../api/hooks/useCodes';
import { useJobSearch, type JobCard, type JobSearchResult } from '../../api/hooks/useJobs';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { FieldAction } from '../../components/Field';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { BasePointModal } from '../../components/map/BasePointModal';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { MultiChips } from '../../components/FilterChips';
import { SkeletonRows } from '../../components/Skeleton';
import { useToast } from '../../components/Toast';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { formatRating, formatWon } from '../../lib/format';
import { GeolocationError, getCurrentPosition } from '../../lib/geolocation';
import { JOB_STATUS, gradeBadge } from '../../lib/labels';
import {
  changeFilters,
  codesOf,
  parseListQuery,
  serverDateErrors,
  toApiRequest,
  type DateFieldErrors,
  type ListQuery,
  type ListSchema,
} from '../../lib/listParams';
import { LIMITS } from '../../lib/limits';
import { useForm } from '../../lib/useForm';
import { dateRangeRule, minWageRule, validate, type Rules } from '../../lib/validation';
import {
  CODE_LABELS,
  DEFAULT_RADIUS,
  LATITUDE_RANGE,
  LONGITUDE_RANGE,
  RADIUS_OPTIONS,
  SCOPED_TYPES,
  SEARCH_SCOPES,
  chipsOf,
  queryChangesOf,
  type CodeKey,
  type Chip,
  type FilterValues,
  type LoadedCodes,
  withBasePoint,
} from './jobSearchFilters';

const SORTS = [
  { value: 'latest', label: '최신순' },
  { value: 'wageDesc', label: '일당 높은순' },
  { value: 'workDateAsc', label: '작업일 빠른순' },
  { value: 'distanceAsc', label: '가까운순' },
] as const;

const PERMISSION_DENIED_MESSAGE =
  '위치 권한이 없어요. 브라우저 설정에서 허용하거나 지도에서 위치를 골라 주세요.';
const POSITION_FAILED_MESSAGE = '현재 위치를 가져오지 못했어요. 지도에서 위치를 골라 주세요.';
const OUTSIDE_MESSAGE = '대한민국 밖의 위치로는 찾을 수 없어요. 지도에서 위치를 다시 골라 주세요.';

const DEFAULT_SORT = 'latest';

const CONDITIONS_ID = 'job-search-conditions';

const FILTER_RULES: Rules<FilterValues> = { minWage: [minWageRule] };

function listSchema(codes: LoadedCodes): ListSchema {
  const anyOf = (options: CodeOption[]) =>
    ({ kind: 'anyOf', values: options.map((option) => option.code) }) as const;
  return {
    fields: {
      keyword: { kind: 'text', max: LIMITS.KEYWORD_MAX },
      searchType: { kind: 'oneOf', values: SCOPED_TYPES },
      regionCode: anyOf(codes.regionCode),
      cropCode: anyOf(codes.cropCode),
      workTypeCode: anyOf(codes.workTypeCode),
      dateFrom: { kind: 'date' },
      dateTo: { kind: 'date' },
      minWage: { kind: 'nonNegativeInt' },
      sort: { kind: 'oneOf', values: SORTS.map((sort) => sort.value) },
      lat: { kind: 'coordinate', ...LATITUDE_RANGE },
      lng: { kind: 'coordinate', ...LONGITUDE_RANGE },
      radiusKm: { kind: 'oneOf', values: RADIUS_OPTIONS },
    },
    ranges: [['dateFrom', 'dateTo']],
  };
}

function filterValuesOf(query: ListQuery): FilterValues {
  const value = (key: keyof FilterValues) => query.values[key] ?? '';
  return {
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

type BasePointControls = {
  radius: string;
  hasPoint: boolean;
  locating: boolean;
  onLocate: () => void;
  onPickOnMap: () => void;
  onRadius: (radius: string) => void;
};

type FilterBarProps = {
  codes: LoadedCodes;
  basePoint: BasePointControls;
  initial: FilterValues;
  selected: Readonly<Record<CodeKey, string[]>>;
  chips: readonly Chip[];
  queryApplied: boolean;
  expanded: boolean;
  urlRangeError: string | null;
  serverErrors: DateFieldErrors;
  onToggle: () => void;
  onReveal: () => void;
  onSearch: (values: FilterValues) => void;
  onCodes: (key: CodeKey, next: string[]) => void;
  onRemoveChip: (chip: Chip) => void;
  onReset: () => void;
};

function isRegionChip(chip: Chip): boolean {
  return 'regionCode' in chip.changes;
}

function isBasePointChip(chip: Chip): boolean {
  return 'lat' in chip.changes;
}

function FilterBar({
  codes,
  basePoint,
  initial,
  selected,
  chips,
  queryApplied,
  expanded,
  urlRangeError,
  serverErrors,
  onToggle,
  onReveal,
  onSearch,
  onCodes,
  onRemoveChip,
  onReset,
}: FilterBarProps) {
  const form = useForm(initial, FILTER_RULES);
  const [rangeError, setRangeError] = useState(urlRangeError);
  const initialKey = JSON.stringify(initial);
  const [seenKey, setSeenKey] = useState(initialKey);
  if (seenKey !== initialKey) {
    setSeenKey(initialKey);
    form.reset();
    setRangeError(urlRangeError);
  }
  const conditionCount = chips.filter(
    (chip) => !isRegionChip(chip) && !isBasePointChip(chip),
  ).length;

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
    <PagePanel label="검색 조건">
      <form noValidate onSubmit={submit}>
        <VStack gap={4}>
          <Grid columns={{ minWidth: 160 }} gap={3} align="end">
            <Select
              label="검색 범위"
              name="searchType"
              size="medium"
              value={form.values.searchType}
              onChange={(event) => form.change('searchType', event.target.value)}
            >
              {SEARCH_SCOPES.map((scope) => (
                <option key={scope.value} value={scope.value}>
                  {scope.label}
                </option>
              ))}
            </Select>
            <GridSpan columns={2}>
              <Input
                label="검색어"
                name="keyword"
                type="search"
                size="medium"
                maxLength={LIMITS.KEYWORD_MAX}
                value={form.values.keyword}
                onChange={(event) => form.change('keyword', event.target.value)}
              />
            </GridSpan>
            <FieldAction>
              <Button type="submit">검색</Button>
            </FieldAction>
          </Grid>
          <HStack gap={2} wrap="wrap" align="end">
            <MultiChips
              label={CODE_LABELS.cropCode}
              options={codes.cropCode}
              selected={selected.cropCode}
              onChange={(next) => onCodes('cropCode', next)}
            />
            <MultiChips
              label={CODE_LABELS.workTypeCode}
              options={codes.workTypeCode}
              selected={selected.workTypeCode}
              onChange={(next) => onCodes('workTypeCode', next)}
            />
            <MultiChips
              label={CODE_LABELS.regionCode}
              options={codes.regionCode}
              selected={selected.regionCode}
              onChange={(next) => onCodes('regionCode', next)}
            />
            <Button
              variant="secondary"
              size="sm"
              aria-expanded={expanded}
              aria-controls={CONDITIONS_ID}
              onClick={onToggle}
            >
              {conditionCount > 0 ? `조건 검색 ${conditionCount}` : '조건 검색'}
            </Button>
            <Button
              variant="secondary"
              size="sm"
              disabled={basePoint.locating}
              onClick={basePoint.onLocate}
            >
              {basePoint.locating ? '위치 확인 중' : '내 위치에서 찾기'}
            </Button>
            <Button variant="secondary" size="sm" onClick={basePoint.onPickOnMap}>
              지도에서 위치 고르기
            </Button>
            <Select
              label="반경"
              name="radiusKm"
              size="medium"
              disabled={!basePoint.hasPoint}
              value={basePoint.radius}
              onChange={(event) => basePoint.onRadius(event.target.value)}
            >
              {RADIUS_OPTIONS.map((radius) => (
                <option key={radius} value={radius}>
                  {radius}km
                </option>
              ))}
            </Select>
          </HStack>
          <fieldset id={CONDITIONS_ID} hidden={!expanded}>
            <VisuallyHidden as="legend">조건 검색</VisuallyHidden>
            <Grid columns={{ minWidth: 160 }} gap={3} align="end">
              <Input
                label="작업일 시작"
                name="dateFrom"
                type="date"
                size="medium"
                value={form.values.dateFrom}
                onChange={(event) => changeDate('dateFrom', event.target.value)}
                error={serverErrors.dateFrom}
              />
              <Input
                label="작업일 종료"
                name="dateTo"
                type="date"
                size="medium"
                value={form.values.dateTo}
                onChange={(event) => changeDate('dateTo', event.target.value)}
                error={rangeError ?? serverErrors.dateTo}
              />
              <Input
                label="최소 일당"
                name="minWage"
                inputMode="numeric"
                size="medium"
                value={form.values.minWage}
                onChange={(event) => form.change('minWage', event.target.value)}
                onBlur={() => form.blur('minWage')}
                error={form.errors.minWage}
              />
              <FieldAction>
                <Button type="submit">적용</Button>
              </FieldAction>
            </Grid>
          </fieldset>
          {(chips.length > 0 || queryApplied || expanded) && (
            <HStack gap={2} wrap="wrap" align="center">
              {chips.map((chip) => (
                <Button
                  key={chip.text}
                  variant="secondary"
                  size="sm"
                  aria-label={`${chip.text} 조건 지우기`}
                  onClick={() => onRemoveChip(chip)}
                >
                  {chip.text}
                </Button>
              ))}
              <Button variant="ghost" size="sm" onClick={reset}>
                초기화
              </Button>
            </HStack>
          )}
        </VStack>
      </form>
    </PagePanel>
  );
}

function workDaysOf(job: JobCard): string {
  const first = job.firstWorkDate ?? '-';
  const count = job.workDayCount ?? 1;
  return count >= 2 ? `${first} 외 ${count - 1}일` : first;
}

function JobCardItem({ job }: { job: JobCard }) {
  return (
    <ListItem
      label={
        <HStack gap={4} align="start">
          {typeof job.thumbnailFileId === 'number' && (
            <Thumbnail
              src={`/api/files/${job.thumbnailFileId}`}
              alt={`${job.title ?? '공고'} 사진`}
            />
          )}
          <VStack gap={2}>
            <Text color="secondary" size="sm">
              공고
            </Text>
            <HStack gap={2} align="center" wrap="wrap">
              <Heading level={3}>
                <Link href={`/jobs/${job.id}`}>{job.title}</Link>
              </Heading>
              <Badge {...JOB_STATUS[job.status]} />
            </HStack>
            <HStack gap={2} wrap="wrap">
              <Text color="secondary">{job.regionName ?? '-'}</Text>
              <Text color="secondary">{job.cropName ?? '-'}</Text>
              <Text color="secondary">{job.workTypeName ?? '-'}</Text>
            </HStack>
            <HStack gap={3} wrap="wrap" align="center">
              <Text size="lg" weight="bold" hasTabularNumbers>
                일당 {formatWon(job.dailyWage ?? 0)}
              </Text>
              <Text color="secondary" hasTabularNumbers>
                남은 {job.remainingHeadcount ?? 0} / {job.headcount ?? 0}명
              </Text>
              <Text color="secondary" hasTabularNumbers>
                {workDaysOf(job)}
              </Text>
              {typeof job.distanceKm === 'number' && (
                <Text color="secondary">약 {job.distanceKm.toFixed(1)} km</Text>
              )}
            </HStack>
            <HStack gap={2} wrap="wrap" align="center">
              <Text color="secondary">구인자 {job.posterName ?? '-'}</Text>
              <Badge {...gradeBadge(job.posterGradeCode)} />
              <Text color="secondary">★{formatRating(job.posterAvgRating)}</Text>
            </HStack>
          </VStack>
        </HStack>
      }
    />
  );
}

function JobResults({
  jobs,
  page,
  widenTo,
  onPage,
  onReset,
}: {
  jobs: UseQueryResult<JobSearchResult>;
  page: number;
  widenTo: string | null;
  onPage: (page: number) => void;
  onReset: () => void;
}) {
  if (jobs.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (jobs.isError) {
    if (Object.keys(serverDateErrors(jobs.error)).length > 0) {
      return null;
    }
    return <AreaError error={jobs.error} onRetry={() => void jobs.refetch()} />;
  }
  if (jobs.data.totalElements === 0) {
    return (
      <EmptyState
        message="조건에 맞는 공고가 없어요."
        link={{ to: '/jobs', label: '초기화', onClick: onReset }}
        secondaryLink={widenTo === null ? undefined : { to: widenTo, label: '전체 범위에서 찾기' }}
      />
    );
  }
  return (
    <VStack gap={4}>
      <List hasDividers>
        {jobs.data.content.map((job) => (
          <JobCardItem key={job.id} job={job} />
        ))}
      </List>
      <Center axis="horizontal">
        <Pagination page={page} totalPages={jobs.data.totalPages} onChange={onPage} />
      </Center>
    </VStack>
  );
}

function JobSearch({ codes }: { codes: LoadedCodes }) {
  const [search, setSearch] = useSearchParams();
  const schema = listSchema(codes);
  const query = withBasePoint(parseListQuery(search, schema));
  const hasPoint = query.values.lat !== undefined;
  const toast = useToast();
  const [locating, setLocating] = useState(false);
  const [picking, setPicking] = useState(false);
  const request = toApiRequest(query, schema);
  const filters = filterValuesOf(query);
  const chips = chipsOf(query.values, codes);
  const selected: Record<CodeKey, string[]> = {
    regionCode: codesOf(query.values.regionCode),
    cropCode: codesOf(query.values.cropCode),
    workTypeCode: codesOf(query.values.workTypeCode),
  };
  const jobs = useJobSearch(
    request.kind === 'ready' ? Object.fromEntries(request.params) : {},
    request.kind === 'ready',
  );
  const serverErrors = serverDateErrors(jobs.error);
  const [resetCount, setResetCount] = useState(0);
  const urlRangeError = request.kind === 'invalidRange' ? request.message : null;
  const revealKey = `${urlRangeError ?? ''} ${Object.values(serverErrors).join(' ')}`.trim();
  const [open, setOpen] = useState(revealKey !== '');
  const [seenRevealKey, setSeenRevealKey] = useState(revealKey);
  if (revealKey !== seenRevealKey) {
    setSeenRevealKey(revealKey);
    if (revealKey !== '') {
      setOpen(true);
    }
  }
  const widens = query.values.keyword !== undefined && query.values.searchType !== undefined;

  function locate(): void {
    setLocating(true);
    getCurrentPosition()
      .then((point) => setBasePoint(point.lat, point.lng))
      .catch((error: unknown) => {
        const denied = error instanceof GeolocationError && error.reason === 'denied';
        toast.show(denied ? PERMISSION_DENIED_MESSAGE : POSITION_FAILED_MESSAGE, 'error');
      })
      .finally(() => setLocating(false));
  }

  function setBasePoint(lat: number, lng: number): boolean {
    const inRange =
      lat >= LATITUDE_RANGE.min &&
      lat <= LATITUDE_RANGE.max &&
      lng >= LONGITUDE_RANGE.min &&
      lng <= LONGITUDE_RANGE.max;
    if (!inRange) {
      toast.show(OUTSIDE_MESSAGE, 'error');
      return false;
    }
    setSearch((current) => changeFilters(current, { lat: String(lat), lng: String(lng) }));
    return true;
  }

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <VStack gap={6}>
      <FilterBar
        key={resetCount}
        codes={codes}
        basePoint={{
          radius: query.values.radiusKm ?? DEFAULT_RADIUS,
          hasPoint,
          locating,
          onLocate: locate,
          onPickOnMap: () => setPicking(true),
          onRadius: (radius) => setSearch(changeFilters(search, { radiusKm: radius })),
        }}
        initial={filters}
        selected={selected}
        chips={chips}
        queryApplied={Object.keys(query.values).length > 0 || query.page > 1}
        expanded={open}
        urlRangeError={urlRangeError}
        serverErrors={serverErrors}
        onToggle={() => setOpen((current) => !current)}
        onReveal={() => setOpen(true)}
        onSearch={(values) => setSearch(changeFilters(search, queryChangesOf(values)))}
        onCodes={(key, next) => setSearch(changeFilters(search, { [key]: next.join(',') }))}
        onRemoveChip={(chip) => setSearch(changeFilters(search, chip.changes))}
        onReset={() => {
          setOpen(false);
          setSearch(new URLSearchParams());
        }}
      />
      <Section role="region" aria-label="공고 목록" variant="transparent" padding={0}>
        <VStack gap={4}>
          <HStack justify="between" align="center" wrap="wrap" gap={3}>
            <Text color="secondary" hasTabularNumbers>
              {jobs.data !== undefined && `총 ${jobs.data.totalElements.toLocaleString('ko-KR')}건`}
            </Text>
            <HStack gap={2} align="center">
              <Text color="secondary" aria-hidden="true">
                정렬
              </Text>
              <Select
                label="정렬"
                labelHidden
                name="sort"
                size="medium"
                value={query.values.sort ?? DEFAULT_SORT}
                onChange={(event) => setSearch(changeFilters(search, { sort: event.target.value }))}
              >
                {SORTS.filter((sort) => hasPoint || sort.value !== 'distanceAsc').map((sort) => (
                  <option key={sort.value} value={sort.value}>
                    {sort.label}
                  </option>
                ))}
              </Select>
            </HStack>
          </HStack>
          {request.kind === 'ready' && (
            <JobResults
              jobs={jobs}
              page={query.page}
              widenTo={widens ? `/jobs?${changeFilters(search, { searchType: null })}` : null}
              onPage={changePage}
              onReset={() => {
                setOpen(false);
                setResetCount((count) => count + 1);
              }}
            />
          )}
        </VStack>
      </Section>
      {picking && (
        <BasePointModal
          current={
            hasPoint ? { lat: Number(query.values.lat), lng: Number(query.values.lng) } : null
          }
          onApply={(point) => {
            if (setBasePoint(point.lat, point.lng)) setPicking(false);
          }}
          onClose={() => setPicking(false)}
        />
      )}
    </VStack>
  );
}

export function JobSearchPage() {
  const codes = useLoadedCodes();
  return (
    <Page>
      <PageHeader title="공고 목록" />
      {codes.status === 'loading' && <SkeletonRows />}
      {codes.status === 'error' && <AreaError error={codes.error} onRetry={codes.retry} />}
      {codes.status === 'ready' && <JobSearch codes={codes.codes} />}
    </Page>
  );
}
