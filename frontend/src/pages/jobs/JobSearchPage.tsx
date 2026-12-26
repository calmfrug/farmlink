import { Grid, GridSpan } from '@astryxdesign/core/Grid';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { List } from '@astryxdesign/core/List';
import { Section } from '@astryxdesign/core/Section';
import { Text } from '@astryxdesign/core/Text';
import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { useState, type FormEvent } from 'react';
import { flushSync } from 'react-dom';
import { useLocation, useSearchParams } from 'react-router-dom';
import { useCodeFilter, waitsForCodes } from '../../api/hooks/useCodes';
import { uniqueById, type CursorListQuery } from '../../api/cursorQuery';
import { useJobSearch, type JobSearchPage as JobSearchPageData } from '../../api/hooks/useJobs';
import { useAuth } from '../../auth/useAuth';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { CodeFilterError } from '../../components/CodeFilter';
import { FieldAction } from '../../components/Field';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { BasePointModal } from '../../components/map/BasePointModal';
import { Select } from '../../components/Select';
import { MultiChips } from '../../components/FilterChips';
import { ListBusy } from '../../components/ListBusy';
import { LoadMore } from '../../components/LoadMore';
import { SkeletonRows } from '../../components/Skeleton';
import { useToast } from '../../components/Toast';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { GeolocationError, getCurrentPosition } from '../../lib/geolocation';
import {
  changeFilters,
  codesOf,
  codeValuesOf,
  parseListQuery,
  serverDateErrors,
  toApiRequest,
  type DateFieldErrors,
  type ListQuery,
  type ListSchema,
} from '../../lib/listParams';
import { LIMITS } from '../../lib/limits';
import { useForm } from '../../lib/useForm';
import { useScrollRestore } from '../../lib/useScrollRestore';
import { dateRangeRule, minWageRule, validate, type Rules } from '../../lib/validation';
import {
  CODE_LABELS,
  DEFAULT_RADIUS,
  LATITUDE_RANGE,
  LONGITUDE_RANGE,
  RADIUS_OPTIONS,
  GUEST_SCOPED_TYPES,
  SCOPED_TYPES,
  SEARCH_SCOPES,
  chipsOf,
  filterCountOf,
  queryChangesOf,
  type CodeKey,
  type Chip,
  type FilterValues,
  type CodeFilters,
  withBasePoint,
} from './jobSearchFilters';
import { JobRow } from './JobRow';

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

const CODE_KEYS: readonly CodeKey[] = ['cropCode', 'workTypeCode', 'regionCode'];

const CONDITIONS_ID = 'job-search-conditions';
const FILTERS_ID = 'job-search-filters';
const RADIUS_REASON_ID = 'job-search-radius-reason';

const FILTER_RULES: Rules<FilterValues> = { minWage: [minWageRule] };

function listSchema(codes: CodeFilters, isGuest: boolean): ListSchema<'/api/jobs'> {
  const codesIn = (key: CodeKey) =>
    ({ kind: 'anyOf', values: codeValuesOf(codes[key].options) }) as const;
  return {
    fields: {
      keyword: { kind: 'text', max: LIMITS.KEYWORD_MAX },
      searchType: { kind: 'oneOf', values: isGuest ? GUEST_SCOPED_TYPES : SCOPED_TYPES },
      regionCode: codesIn('regionCode'),
      cropCode: codesIn('cropCode'),
      workTypeCode: codesIn('workTypeCode'),
      dateFrom: { kind: 'date' },
      dateTo: { kind: 'date' },
      minWage: { kind: 'nonNegativeInt' },
      sort: { kind: 'oneOf', values: SORTS.map((sort) => sort.value) },
      lat: { kind: 'coordinate', ...LATITUDE_RANGE },
      lng: { kind: 'coordinate', ...LONGITUDE_RANGE },
      radiusKm: { kind: 'oneOf', values: RADIUS_OPTIONS },
    },
    ranges: [['dateFrom', 'dateTo']],
    usesCursor: true,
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

function useCodeFilters(): CodeFilters {
  return {
    regionCode: useCodeFilter('REGION'),
    cropCode: useCodeFilter('CROP'),
    workTypeCode: useCodeFilter('WORK_TYPE'),
  };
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
  isGuest: boolean;
  codes: CodeFilters;
  basePoint: BasePointControls;
  initial: FilterValues;
  selected: Readonly<Record<CodeKey, string[]>>;
  chips: readonly Chip[];
  filterCount: number;
  queryApplied: boolean;
  expanded: boolean;
  urlRangeError: string | null;
  serverErrors: DateFieldErrors;
  onToggle: () => void;
  onReveal: () => void;
  onSearch: (values: FilterValues) => void;
  onCodes: (key: CodeKey, next: string[], values: FilterValues | null) => void;
  onRemoveChip: (chip: Chip) => void;
  onReset: () => void;
};

function isRegionChip(chip: Chip): boolean {
  return 'regionCode' in chip.changes;
}

function isBasePointChip(chip: Chip): boolean {
  return 'lat' in chip.changes;
}

function BasePointLogin() {
  const location = useLocation();
  return (
    <Link href={`/login?next=${encodeURIComponent(location.pathname + location.search)}`}>
      로그인하고 가까운 공고 찾기
    </Link>
  );
}

function BasePointFields({ basePoint }: { basePoint: BasePointControls }) {
  return (
    <>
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
        aria-describedby={basePoint.hasPoint ? undefined : RADIUS_REASON_ID}
        value={basePoint.radius}
        onChange={(event) => basePoint.onRadius(event.target.value)}
      >
        {RADIUS_OPTIONS.map((radius) => (
          <option key={radius} value={radius}>
            {radius}km
          </option>
        ))}
      </Select>
      {!basePoint.hasPoint && (
        <Text id={RADIUS_REASON_ID} color="secondary">
          기준 위치를 정하면 반경을 고를 수 있어요.
        </Text>
      )}
    </>
  );
}

function FilterBar({
  isGuest,
  codes,
  basePoint,
  initial,
  selected,
  chips,
  filterCount,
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
  const narrow = useMediaQuery('(max-width: 820px)');
  const form = useForm(initial, FILTER_RULES);
  const [rangeError, setRangeError] = useState(urlRangeError);
  const errorKey = `${urlRangeError ?? ''} ${Object.values(serverErrors).join(' ')}`.trim();
  const [filtersOpen, setFiltersOpen] = useState(errorKey !== '');
  const [seenErrorKey, setSeenErrorKey] = useState(errorKey);
  if (seenErrorKey !== errorKey) {
    setSeenErrorKey(errorKey);
    if (errorKey !== '') {
      setFiltersOpen(true);
    }
  }
  const initialKey = JSON.stringify(initial);
  const [seenKey, setSeenKey] = useState(initialKey);
  if (seenKey !== initialKey) {
    setSeenKey(initialKey);
    form.reset();
    setRangeError(urlRangeError);
    if (urlRangeError !== null) {
      setFiltersOpen(true);
    }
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
    setFiltersOpen(false);
    onReset();
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    if (Object.keys(validate(form.values, FILTER_RULES)).length > 0) {
      flushSync(() => {
        onReveal();
        setFiltersOpen(true);
      });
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
      setFiltersOpen(true);
    }
  }

  function changeCodes(key: CodeKey, next: string[]): void {
    const message = dateRangeRule(form.values.dateFrom, form.values.dateTo);
    setRangeError(message);
    form.blur('minWage');
    if (message === null && Object.keys(validate(form.values, FILTER_RULES)).length === 0) {
      onCodes(key, next, form.values);
      return;
    }
    onReveal();
    setFiltersOpen(true);
    onCodes(key, next, null);
  }

  const keywordInput = (
    <Input
      label="검색어"
      name="keyword"
      type="search"
      size="medium"
      maxLength={LIMITS.KEYWORD_MAX}
      value={form.values.keyword}
      onChange={(event) => form.change('keyword', event.target.value)}
    />
  );
  const searchButton = <Button type="submit">검색</Button>;
  const scopeSelect = (
    <Select
      label="검색 범위"
      name="searchType"
      size="medium"
      value={form.values.searchType}
      onChange={(event) => form.change('searchType', event.target.value)}
    >
      {SEARCH_SCOPES.filter((scope) => !isGuest || scope.value !== 'poster').map((scope) => (
        <option key={scope.value} value={scope.value}>
          {scope.label}
        </option>
      ))}
    </Select>
  );
  const codeAndPointControls = (
    <VStack gap={2}>
      <HStack gap={2} wrap="wrap" align="end">
        <MultiChips
          label={CODE_LABELS.cropCode}
          options={codes.cropCode.options}
          selected={selected.cropCode}
          onChange={(next) => changeCodes('cropCode', next)}
        />
        <MultiChips
          label={CODE_LABELS.workTypeCode}
          options={codes.workTypeCode.options}
          selected={selected.workTypeCode}
          onChange={(next) => changeCodes('workTypeCode', next)}
        />
        <MultiChips
          label={CODE_LABELS.regionCode}
          options={codes.regionCode.options}
          selected={selected.regionCode}
          onChange={(next) => changeCodes('regionCode', next)}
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
        {isGuest ? <BasePointLogin /> : <BasePointFields basePoint={basePoint} />}
      </HStack>
      <CodeFilterError
        filters={CODE_KEYS.map((key) => ({
          label: CODE_LABELS[key],
          filter: codes[key],
          appliedCount: selected[key].length,
          onClear: () => changeCodes(key, []),
        }))}
      />
    </VStack>
  );
  const conditionsFieldset = (
    <fieldset id={CONDITIONS_ID} hidden={!expanded}>
      <VisuallyHidden as="legend">조건 검색</VisuallyHidden>
      <Grid columns={{ minWidth: 160 }} gap={3} align="start">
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
  );
  const chipsRow =
    chips.length > 0 || queryApplied || (expanded && (!narrow || filtersOpen)) ? (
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
    ) : null;

  if (narrow) {
    return (
      <PagePanel label="검색 조건">
        <form noValidate onSubmit={submit}>
          <VStack gap={4}>
            <Grid columns={{ minWidth: 160 }} gap={3} align="end">
              {keywordInput}
              <HStack gap={2} align="end">
                {searchButton}
                <Button
                  variant="secondary"
                  aria-expanded={filtersOpen}
                  aria-controls={FILTERS_ID}
                  onClick={() => setFiltersOpen((current) => !current)}
                >
                  {filterCount > 0 ? `필터 ${filterCount}` : '필터'}
                </Button>
              </HStack>
            </Grid>
            <fieldset id={FILTERS_ID} hidden={!filtersOpen}>
              <VisuallyHidden as="legend">필터</VisuallyHidden>
              <VStack gap={4}>
                {scopeSelect}
                {codeAndPointControls}
                {conditionsFieldset}
              </VStack>
            </fieldset>
            {chipsRow}
          </VStack>
        </form>
      </PagePanel>
    );
  }

  return (
    <PagePanel label="검색 조건">
      <form noValidate onSubmit={submit}>
        <VStack gap={4}>
          <Grid columns={{ minWidth: 160 }} gap={3} align="end">
            {scopeSelect}
            <GridSpan columns={2}>{keywordInput}</GridSpan>
            <HStack>{searchButton}</HStack>
          </Grid>
          {codeAndPointControls}
          {conditionsFieldset}
          {chipsRow}
        </VStack>
      </form>
    </PagePanel>
  );
}

function totalLabel(first: JobSearchPageData | undefined): string | null {
  if (first?.totalElements == null) {
    return null;
  }
  if (first.totalElements === 0 && first.totalCapped === true) {
    return null;
  }
  const total = `총 ${first.totalElements.toLocaleString('ko-KR')}건`;
  return first.totalCapped === true ? `${total} 이상` : total;
}

function JobResults({
  jobs,
  isDistanceSort,
  widenTo,
  onReset,
}: {
  jobs: CursorListQuery<JobSearchPageData>;
  isDistanceSort: boolean;
  widenTo: string | null;
  onReset: () => void;
}) {
  if (Object.keys(serverDateErrors(jobs.error)).length > 0) {
    return null;
  }
  return (
    <QueryArea query={jobs} rows={4}>
      {(data) => {
        const rows = uniqueById(data.pages.flatMap((page) => page.content));
        if (rows.length === 0 && !jobs.hasNextPage) {
          return (
            <EmptyState
              message="조건에 맞는 공고가 없어요."
              link={{ to: '/jobs', label: '초기화', onClick: onReset }}
              secondaryLink={
                widenTo === null ? undefined : { to: widenTo, label: '전체 범위에서 찾기' }
              }
            />
          );
        }
        return (
          <ListBusy busy={jobs.isPlaceholderData}>
            <VStack gap={4}>
              {rows.length > 0 && (
                <List hasDividers>
                  {rows.map((job) => (
                    <JobRow key={job.id} job={job} />
                  ))}
                </List>
              )}
              {jobs.hasNextPage && data.pages.at(-1)?.content.length === 0 && (
                <Text role="status" color="secondary">
                  여기까지는 맞는 공고가 없어요. [더 보기]를 누르면 이어서 찾아요.
                </Text>
              )}
              <LoadMore query={jobs} loaded={`공고 ${rows.length}건을 불러왔어요.`} />
              {isDistanceSort && !jobs.hasNextPage && data.pages[0]?.totalCapped && (
                <Text color="secondary">
                  가까운순은 1,000건까지만 보여요. 반경이나 조건을 좁히면 더 찾기 쉬워요.
                </Text>
              )}
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
  );
}

function JobSearch({ codes, isGuest }: { codes: CodeFilters; isGuest: boolean }) {
  const [search, setSearch] = useSearchParams();
  const schema = listSchema(codes, isGuest);
  const query = withBasePoint(parseListQuery(search, schema), isGuest);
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
  useScrollRestore(jobs.data !== undefined && !jobs.isPlaceholderData);
  const total = totalLabel(jobs.data?.pages[0]);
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

  return (
    <VStack gap={6}>
      <FilterBar
        key={resetCount}
        isGuest={isGuest}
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
        filterCount={filterCountOf(query.values)}
        queryApplied={Object.keys(query.values).length > 0}
        expanded={open}
        urlRangeError={urlRangeError}
        serverErrors={serverErrors}
        onToggle={() => setOpen((current) => !current)}
        onReveal={() => setOpen(true)}
        onSearch={(values) => setSearch(changeFilters(search, queryChangesOf(values)))}
        onCodes={(key, next, values) =>
          setSearch(
            changeFilters(search, {
              ...(values === null ? {} : queryChangesOf(values)),
              [key]: next.join(','),
            }),
          )
        }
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
              {total}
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
              isDistanceSort={query.values.sort === 'distanceAsc'}
              widenTo={widens ? `/jobs?${changeFilters(search, { searchType: null })}` : null}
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
  const codes = useCodeFilters();
  const auth = useAuth();
  const [search] = useSearchParams();
  const isLoading = auth.status === 'loading' || waitsForCodes(codes, CODE_KEYS, search);
  return (
    <Page>
      <PageHeader title="공고 목록" />
      {isLoading ? (
        <SkeletonRows />
      ) : (
        <JobSearch codes={codes} isGuest={auth.status !== 'member'} />
      )}
    </Page>
  );
}
