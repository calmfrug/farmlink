import type { CodeFilter } from '../../api/hooks/useCodes';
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

function periodText(from: string, to: string): string {
  if (from !== '' && to !== '') {
    return `작업일: ${from} ~ ${to}`;
  }
  return from !== '' ? `작업일: ${from}부터` : `작업일: ${to}까지`;
}

export function chipsOf(applied: Readonly<Record<string, string>>, codes: CodeFilters): Chip[] {
  const regionOptions = codes.regionCode.options;
  const regions = regionOptions === null ? [] : codesOf(applied.regionCode);
  const chips: Chip[] = regions.map((code) => ({
    text: `${CODE_LABELS.regionCode}: ${regionOptions?.find((option) => option.code === code)?.codeName ?? code}`,
    changes: { regionCode: regions.filter((other) => other !== code).join(',') || null },
  }));
  const from = applied.dateFrom ?? '';
  const to = applied.dateTo ?? '';
  if (from !== '' || to !== '') {
    chips.push({ text: periodText(from, to), changes: { dateFrom: null, dateTo: null } });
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
      text: `최소 일당: ${formatWon(Number(applied.minWage))}`,
      changes: { minWage: null },
    });
  }
  return chips;
}

export function filterCountOf(applied: Readonly<Record<string, string>>): number {
  const present = (key: string) => (applied[key] ?? '') !== '';
  let count = 0;
  if (present('regionCode')) count += 1;
  if (present('cropCode')) count += 1;
  if (present('workTypeCode')) count += 1;
  if (present('dateFrom') || present('dateTo')) count += 1;
  if (present('minWage')) count += 1;
  if (present('lat') && present('lng')) count += 1;
  const searchType = applied.searchType ?? 'all';
  if (searchType !== '' && searchType !== 'all') count += 1;
  return count;
}

export function queryChangesOf(values: FilterValues): Record<string, string> {
  const keyword = values.keyword.trim();
  const scoped = keyword !== '' && values.searchType !== 'all';
  return {
    keyword,
    searchType: scoped ? values.searchType : '',
    dateFrom: values.dateFrom,
    dateTo: values.dateTo,
    minWage: withoutSeparators(values.minWage),
  };
}
