import type { CodeFilter } from '../../api/hooks/useCodes';
import { dayOfMonth, formatDay, monthOf } from '../../lib/date';
import { formatWon } from '../../lib/format';
import { codesOf, type ListQuery } from '../../lib/listParams';
import { withoutSeparators } from '../../lib/validation';

export const SEARCH_SCOPES = [
  { value: 'all', label: '전체' },
  { value: 'title', label: '제목' },
  { value: 'content', label: '내용' },
  { value: 'poster', label: '작성자' },
] as const;

export const SCOPED_TYPES = ['title', 'content', 'poster'] as const;
export const GUEST_SCOPED_TYPES = ['title', 'content'] as const;

export type CodeKey = 'regionCode' | 'cropCode' | 'workTypeCode';
export type CodeFilters = Record<CodeKey, CodeFilter>;

export const CODE_LABELS: Readonly<Record<CodeKey, string>> = {
  regionCode: '지역',
  cropCode: '품목',
  workTypeCode: '작업 종류',
};

export type FilterValues = Record<
  'dateFrom' | 'dateTo' | 'minWage' | 'keyword' | 'searchType',
  string
>;

export const WAGE_TYPES = [
  { value: 'all', label: '전체' },
  { value: 'HOURLY', label: '시급' },
  { value: 'DAILY', label: '일당' },
] as const;

export const SORTS = [
  { value: 'latest', label: '최신순' },
  { value: 'wageDesc', label: '하루 급여 높은순' },
  { value: 'workDateAsc', label: '작업일 빠른순' },
  { value: 'distanceAsc', label: '가까운순' },
] as const;

export type Sort = (typeof SORTS)[number]['value'];

export function sortsFor({ hasPoint, isDay }: { hasPoint: boolean; isDay: boolean }) {
  return SORTS.filter(
    ({ value }) => (value !== 'distanceAsc' || hasPoint) && (value !== 'workDateAsc' || !isDay),
  );
}

export const RADIUS_OPTIONS = ['1', '3', '5', '10', '20', '50'] as const;
export const DEFAULT_RADIUS = '10';
export const LATITUDE_RANGE = { min: 33.0, max: 38.7 } as const;
export const LONGITUDE_RANGE = { min: 124.5, max: 132.0 } as const;

const BASE_POINT_KEYS = ['lat', 'lng', 'radiusKm'];

export function withBasePoint(query: ListQuery, isGuest: boolean): ListQuery {
  if (!isGuest && query.values.lat !== undefined && query.values.lng !== undefined) {
    return query;
  }
  const kept = Object.entries(query.values).filter(
    ([key, value]) =>
      !BASE_POINT_KEYS.includes(key) && !(key === 'sort' && value === 'distanceAsc'),
  );
  return { page: query.page, values: Object.fromEntries(kept) };
}

export type Chip = { text: string; changes: Readonly<Record<string, string | null>> };

export type Period = { from: string; to: string };

export function dayOf(values: Readonly<Record<string, string>>): string | null {
  const { dateFrom, dateTo } = values;
  return dateFrom !== undefined && dateFrom === dateTo ? dateFrom : null;
}

export function periodOf(values: Readonly<Record<string, string>>): Period | null {
  const { dateFrom, dateTo } = values;
  if (dayOf(values) !== null || (dateFrom === undefined && dateTo === undefined)) {
    return null;
  }
  return { from: dateFrom ?? '', to: dateTo ?? '' };
}

function between(from: string, to: string): string {
  if (from !== '' && to !== '') {
    return `${from} ~ ${to}`;
  }
  return from !== '' ? `${from}부터` : `${to}까지`;
}

function periodDate(date: string): string {
  return date === '' ? '' : `${monthOf(date)}월 ${dayOfMonth(date)}일`;
}

export function titleOf(day: string | null, period: Period | null): string {
  if (day !== null) {
    return formatDay(day);
  }
  return period === null ? '공고 목록' : between(periodDate(period.from), periodDate(period.to));
}

export function chipsOf(applied: Readonly<Record<string, string>>, codes: CodeFilters): Chip[] {
  const chips: Chip[] = [];
  if (applied.keyword !== undefined) {
    const scope = SEARCH_SCOPES.find(
      ({ value }) => value !== 'all' && value === applied.searchType,
    )?.label;
    chips.push({
      text: `${scope ?? '검색어'}: ${applied.keyword}`,
      changes: { keyword: null, searchType: null },
    });
  }
  const regionOptions = codes.regionCode.options;
  const regions = regionOptions === null ? [] : codesOf(applied.regionCode);
  for (const code of regions) {
    chips.push({
      text: `${CODE_LABELS.regionCode}: ${regionOptions?.find((option) => option.code === code)?.codeName ?? code}`,
      changes: { regionCode: regions.filter((other) => other !== code).join(',') || null },
    });
  }
  const period = periodOf(applied);
  if (period !== null) {
    chips.push({
      text: `작업일: ${between(period.from, period.to)}`,
      changes: { dateFrom: null, dateTo: null },
    });
  }
  if (applied.lat !== undefined) {
    chips.push({
      text: `반경: ${applied.radiusKm ?? DEFAULT_RADIUS}km 이내`,
      changes: {
        lat: null,
        lng: null,
        radiusKm: null,
        ...(applied.sort === 'distanceAsc' ? { sort: null } : {}),
      },
    });
  }
  if (applied.minWage !== undefined) {
    chips.push({
      text: `최소 하루 급여: ${formatWon(Number(applied.minWage))}`,
      changes: { minWage: null },
    });
  }
  return chips;
}

export function conditionCountOf(applied: Readonly<Record<string, string>>): number {
  return [
    applied.keyword !== undefined,
    periodOf(applied) !== null,
    applied.minWage !== undefined,
  ].filter(Boolean).length;
}

export function filterValuesOf(applied: Readonly<Record<string, string>>): FilterValues {
  const period = periodOf(applied);
  return {
    dateFrom: period?.from ?? '',
    dateTo: period?.to ?? '',
    minWage: applied.minWage ?? '',
    keyword: applied.keyword ?? '',
    searchType: applied.searchType ?? 'all',
  };
}

export function queryChangesOf(
  values: FilterValues,
  applied: Readonly<Record<string, string>>,
): Record<string, string> {
  const keyword = values.keyword.trim();
  const keepsDay = dayOf(applied) !== null && values.dateFrom === '' && values.dateTo === '';
  const scoped = keyword !== '' && values.searchType !== 'all';
  return {
    keyword,
    searchType: scoped ? values.searchType : '',
    minWage: withoutSeparators(values.minWage),
    ...(keepsDay ? {} : { dateFrom: values.dateFrom, dateTo: values.dateTo }),
  };
}
