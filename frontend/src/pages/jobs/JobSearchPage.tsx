import { useMediaQuery } from '@astryxdesign/core/hooks';
import { Text } from '@astryxdesign/core/Text';
import { ArrowUpDown } from 'lucide-react';
import { useCallback, useEffectEvent, useLayoutEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { uniqueById, type CursorListQuery } from '../../api/cursorQuery';
import { useCodeFilter, waitsForCodes } from '../../api/hooks/useCodes';
import {
  useJobDateCounts,
  useJobSearch,
  type JobSearchPage as JobSearchPageData,
} from '../../api/hooks/useJobs';
import { useAuth } from '../../auth/useAuth';
import { Button } from '../../components/Button';
import { ButtonLink } from '../../components/ButtonLink';
import type { DayCounts } from '../../components/DayButton';
import { DayCalendar } from '../../components/DayCalendar';
import { DayStrip } from '../../components/DayStrip';
import { EmptyState } from '../../components/EmptyState';
import { ListBusy } from '../../components/ListBusy';
import { LoadMore } from '../../components/LoadMore';
import { BasePointModal } from '../../components/map/BasePointModal';
import { MenuSelect } from '../../components/MenuSelect';
import { Page } from '../../components/Page';
import { QueryArea } from '../../components/QueryArea';
import { RowList } from '../../components/RowList';
import { SkeletonRows } from '../../components/Skeleton';
import { useToast } from '../../components/Toast';
import { addDays, formatDay, todayKst } from '../../lib/date';
import { GeolocationError, getCurrentPosition, type CurrentPosition } from '../../lib/geolocation';
import { LIMITS } from '../../lib/limits';
import {
  changeFilters,
  codeValuesOf,
  parseListQuery,
  serverDateErrors,
  toApiRequest,
  type ListSchema,
} from '../../lib/listParams';
import { usePageTitle } from '../../lib/pageTitle';
import { useScrollRestore } from '../../lib/useScrollRestore';
import { withViewTransition } from '../../lib/viewTransition';
import { NARROW_SCREEN } from '../../routes/narrowScreen';
import { BasePointFields, BasePointLogin, JobFilters } from './JobFilters';
import { JobRow } from './JobRow';
import {
  chipsOf,
  dayOf,
  GUEST_SCOPED_TYPES,
  LATITUDE_RANGE,
  LONGITUDE_RANGE,
  periodOf,
  queryChangesOf,
  RADIUS_OPTIONS,
  SCOPED_TYPES,
  SORTS,
  sortsFor,
  titleOf,
  withBasePoint,
  type CodeFilters,
  type CodeKey,
} from './jobSearchFilters';

const PERMISSION_DENIED_MESSAGE =
  '위치 권한이 없어요. 브라우저 설정에서 허용하거나 지도에서 위치를 골라 주세요.';
const POSITION_FAILED_MESSAGE = '현재 위치를 가져오지 못했어요. 지도에서 위치를 골라 주세요.';
const OUTSIDE_MESSAGE = '대한민국 밖의 위치로는 찾을 수 없어요. 지도에서 위치를 다시 골라 주세요.';

const COUNTED_DAYS = 42;
const CODE_KEYS: readonly CodeKey[] = ['cropCode', 'workTypeCode', 'regionCode'];
const NOT_COUNTED = new Set(['dateFrom', 'dateTo', 'sort']);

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
      wageType: { kind: 'oneOf', values: ['DAILY', 'HOURLY'] },
      sort: { kind: 'oneOf', values: SORTS.map((sort) => sort.value) },
      lat: { kind: 'coordinate', ...LATITUDE_RANGE },
      lng: { kind: 'coordinate', ...LONGITUDE_RANGE },
      radiusKm: { kind: 'oneOf', values: RADIUS_OPTIONS },
    },
    ranges: [['dateFrom', 'dateTo']],
    usesCursor: true,
  };
}

function useCodeFilters(): CodeFilters {
  return {
    regionCode: useCodeFilter('REGION'),
    cropCode: useCodeFilter('CROP'),
    workTypeCode: useCodeFilter('WORK_TYPE'),
  };
}

function useDayCounts(values: Readonly<Record<string, string>>, isReady: boolean) {
  const today = todayKst();
  const lastCounted = addDays(today, COUNTED_DAYS - 1);
  const [shown, setShown] = useState({ first: today, last: lastCounted });
  const conditions = Object.fromEntries(
    Object.entries(values).filter(([key]) => !NOT_COUNTED.has(key)),
  );
  const onShow = useCallback((first: string, last: string) => setShown({ first, last }), []);
  const near = useJobDateCounts(conditions, isReady ? { from: today, to: lastCounted } : null);
  const isLater = shown.first > today;
  const later = useJobDateCounts(
    conditions,
    isReady && isLater ? { from: shown.first, to: shown.last } : null,
  );
  const onCalendar = isLater ? later : near;
  const countsOf = ({ data, isError, isPlaceholderData }: typeof near): DayCounts | undefined =>
    data === undefined || isError || (isLater && isPlaceholderData)
      ? undefined
      : Object.fromEntries(data.map(({ workDate, count }) => [workDate, count]));
  const counted = [...(near.data ?? []), ...(isLater ? (later.data ?? []) : [])]
    .filter(({ count }) => count > 0)
    .map(({ workDate }) => workDate)
    .sort();
  const [first] = counted;
  return {
    counts: countsOf(onCalendar),
    isWaiting: near.isPending || near.isPlaceholderData,
    firstDay: near.isError || first === undefined || first > lastCounted ? null : first,
    nextDayAfter: (day: string) => counted.find((date) => date > day) ?? null,
    onShow,
  };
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

type EmptyActions = {
  widenTo: string | null;
  canReset: boolean;
  nextDay: string | null;
  onDay: (day: string) => void;
  onReset: () => void;
  onClear: () => void;
};

function NoJobs({
  day,
  actions: { widenTo, canReset, nextDay, onDay, onReset, onClear },
}: {
  day: string | null;
  actions: EmptyActions;
}) {
  const widen = widenTo === null ? undefined : { to: widenTo, label: '전체 범위에서 찾기' };
  const reset = { to: '/jobs', label: '초기화', onClick: onReset };
  if (day === null) {
    return <EmptyState message="조건에 맞는 공고가 없어요." link={reset} secondaryLink={widen} />;
  }
  return (
    <section className="no-jobs">
      <h2>이날은 일자리가 없어요</h2>
      {nextDay !== null && (
        <Button onClick={() => withViewTransition(() => onDay(nextDay))}>
          {`${formatDay(nextDay)} 보기`}
        </Button>
      )}
      {widenTo !== null && (
        <ButtonLink to={widenTo} variant="secondary">
          전체 범위에서 찾기
        </ButtonLink>
      )}
      {canReset && (
        <Button variant="secondary" onClick={onClear}>
          초기화
        </Button>
      )}
    </section>
  );
}

function JobResults({
  jobs,
  title,
  day,
  isDistanceSort,
  emptyActions,
}: {
  jobs: CursorListQuery<JobSearchPageData>;
  title: string;
  day: string | null;
  isDistanceSort: boolean;
  emptyActions: EmptyActions;
}) {
  if (Object.keys(serverDateErrors(jobs.error)).length > 0) {
    return null;
  }
  return (
    <QueryArea query={jobs} rows={4}>
      {(data) => {
        const rows = uniqueById(data.pages.flatMap((page) => page.content));
        if (rows.length === 0 && !jobs.hasNextPage) {
          return <NoJobs day={day} actions={emptyActions} />;
        }
        return (
          <ListBusy busy={jobs.isPlaceholderData}>
            {rows.length > 0 && (
              <RowList label={title}>
                {rows.map((job) => (
                  <JobRow key={job.id} job={job} day={day} />
                ))}
              </RowList>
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
          </ListBusy>
        );
      }}
    </QueryArea>
  );
}

export function JobSearchPage() {
  const codes = useCodeFilters();
  const auth = useAuth();
  const toast = useToast();
  const isNarrow = useMediaQuery(NARROW_SCREEN);
  const [search, setSearch] = useSearchParams();
  const [locating, setLocating] = useState(false);
  const [picking, setPicking] = useState(false);
  const [resetCount, setResetCount] = useState(0);
  const isReady = auth.status !== 'loading' && !waitsForCodes(codes, CODE_KEYS, search);
  const isGuest = auth.status !== 'member';
  const schema = listSchema(codes, isGuest);
  const { values } = withBasePoint(parseListQuery(search, schema), isGuest);
  const hasPoint = values.lat !== undefined;

  const dayCounts = useDayCounts(values, isReady);
  const period = periodOf(values);
  const pickedDay = dayOf(values);
  const day = pickedDay ?? (period === null ? dayCounts.firstDay : null);
  const waitsForDay = pickedDay === null && period === null && dayCounts.isWaiting;

  const sorts = sortsFor({ hasPoint, isDay: day !== null });
  const sort =
    sorts.find(({ value }) => value === values.sort)?.value ??
    (hasPoint ? 'distanceAsc' : 'latest');
  const request = toApiRequest(
    {
      page: 1,
      values: {
        ...Object.fromEntries(Object.entries(values).filter(([key]) => key !== 'sort')),
        ...(day === null ? {} : { dateFrom: day, dateTo: day }),
        ...(sort === 'latest' ? {} : { sort }),
      },
    },
    schema,
  );
  const jobs = useJobSearch(
    request.kind === 'ready' ? Object.fromEntries(request.params) : {},
    isReady && !waitsForDay && request.kind === 'ready',
  );
  const isFirstLoad = !isReady || (request.kind === 'ready' && jobs.isPending);
  useScrollRestore(jobs.data !== undefined && !jobs.isPlaceholderData);

  const title = titleOf(day, request.kind === 'ready' ? period : null);
  usePageTitle(day === null ? title : `${title} 일자리`);
  const total = day === null ? totalLabel(jobs.data?.pages[0]) : null;
  const canReset = Object.keys(values).some(
    (key) => pickedDay === null || (key !== 'dateFrom' && key !== 'dateTo'),
  );
  const widens = values.keyword !== undefined && values.searchType !== undefined;
  const change = (changes: Readonly<Record<string, string | null>>) =>
    setSearch((current) => changeFilters(current, changes));
  const pickDay = (next: string) => change({ dateFrom: next, dateTo: next });

  const resetInputs = () => setResetCount((count) => count + 1);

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
    change({ lat: String(lat), lng: String(lng) });
    return true;
  }

  const onLocated = useEffectEvent((point: CurrentPosition) => setBasePoint(point.lat, point.lng));
  const onLocateFailed = useEffectEvent((error: unknown) => {
    const denied = error instanceof GeolocationError && error.reason === 'denied';
    toast.show(denied ? PERMISSION_DENIED_MESSAGE : POSITION_FAILED_MESSAGE, 'error');
  });

  // 다음 화면의 파일을 받는 동안 React는 이 화면을 숨긴 채 남겨 둔다. 그때 useEffect는 정리되지 않고 useLayoutEffect는 정리된다.
  useLayoutEffect(() => {
    if (!locating || isGuest) {
      return;
    }
    let active = true;
    getCurrentPosition()
      .then((point) => active && onLocated(point))
      .catch((error: unknown) => active && onLocateFailed(error))
      .finally(() => active && setLocating(false));
    return () => {
      active = false;
      setLocating(false);
    };
  }, [locating, isGuest]);

  return (
    <Page>
      <article className="job-search">
        <aside aria-label="찾는 조건">
          {auth.status === 'loading' ? (
            <p className="base-point-wait" aria-hidden="true" />
          ) : isGuest ? (
            <BasePointLogin />
          ) : (
            <BasePointFields
              radius={values.radiusKm}
              hasPoint={hasPoint}
              locating={locating}
              onLocate={() => setLocating(true)}
              onPickOnMap={() => setPicking(true)}
              onRadius={(radiusKm) => change({ radiusKm })}
            />
          )}
          {isNarrow ? (
            <DayStrip selected={day} counts={dayCounts.counts} onChange={pickDay} />
          ) : (
            <DayCalendar
              selected={day}
              counts={dayCounts.counts}
              onChange={pickDay}
              onShow={dayCounts.onShow}
            />
          )}
          <JobFilters
            key={resetCount}
            isGuest={isGuest}
            codes={codes}
            applied={values}
            chips={chipsOf(values, codes)}
            canReset={canReset}
            urlRangeError={request.kind === 'invalidRange' ? request.message : null}
            serverErrors={serverDateErrors(jobs.error)}
            onSearch={(form) => change(queryChangesOf(form, values))}
            onPick={(key, next, form) =>
              change({ ...(form === null ? {} : queryChangesOf(form, values)), [key]: next })
            }
            onRemoveChip={(chip) => change(chip.changes)}
            onReset={() => setSearch(new URLSearchParams())}
          />
        </aside>
        <section aria-label="공고 목록" className={isFirstLoad ? 'job-list-loading' : undefined}>
          <header className="job-search-head">
            <h1 className="page-title">{title}</h1>
            <MenuSelect
              label="정렬"
              variant="ghost"
              icon={<ArrowUpDown size={16} aria-hidden="true" />}
              value={sort}
              options={sorts}
              onChange={(next) => withViewTransition(() => change({ sort: next }))}
            />
            {total !== null && <p>{total}</p>}
          </header>
          {!isReady && <SkeletonRows rows={4} />}
          {isReady && request.kind === 'ready' && (
            <JobResults
              jobs={jobs}
              title={title}
              day={day}
              isDistanceSort={sort === 'distanceAsc'}
              emptyActions={{
                widenTo: widens ? `/jobs?${changeFilters(search, { searchType: null })}` : null,
                canReset,
                nextDay: day === null ? null : dayCounts.nextDayAfter(day),
                onDay: pickDay,
                onReset: resetInputs,
                onClear: () => {
                  resetInputs();
                  setSearch(new URLSearchParams());
                },
              }}
            />
          )}
        </section>
      </article>
      {picking && (
        <BasePointModal
          current={hasPoint ? { lat: Number(values.lat), lng: Number(values.lng) } : null}
          onApply={(point) => {
            if (setBasePoint(point.lat, point.lng)) {
              setLocating(false);
              setPicking(false);
            }
          }}
          onClose={() => setPicking(false)}
        />
      )}
    </Page>
  );
}
