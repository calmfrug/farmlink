import type { CodeFilter } from '../../api/hooks/useCodes';
import type { PayType } from '../../components/PayTypeField';
import { formatWon } from '../../lib/format';
import { withoutSeparators } from '../../lib/validation';
import { desiredPayLabel } from '../../lib/workTime';

export const SEARCH_SCOPES = [
  { value: 'all', label: '전체' },
  { value: 'title', label: '제목' },
  { value: 'content', label: '소개' },
  { value: 'seeker', label: '작성자' },
] as const;

export type CodeKey = 'regionCode' | 'workTypeCode';
export type CodeFilters = Record<CodeKey, CodeFilter>;

export const CODE_LABELS: Readonly<Record<CodeKey, string>> = {
  regionCode: '지역',
  workTypeCode: '작업 종류',
};
export const CODE_KEYS: readonly CodeKey[] = ['regionCode', 'workTypeCode'];

export type FilterValues = {
  keyword: string;
  searchType: string;
  dateFrom: string;
  dateTo: string;
  wageType: PayType;
  maxWage: string;
};

type Applied = Readonly<Record<string, string>>;

export type Chip = { text: string; changes: Readonly<Record<string, string | null>> };

export function filterValuesOf(applied: Applied): FilterValues {
  return {
    keyword: applied.keyword ?? '',
    searchType: applied.searchType ?? 'all',
    dateFrom: applied.dateFrom ?? '',
    dateTo: applied.dateTo ?? '',
    wageType: applied.maxWage !== undefined && applied.wageType === 'HOURLY' ? 'HOURLY' : 'DAILY',
    maxWage: applied.maxWage ?? '',
  };
}

export function queryChangesOf(values: FilterValues): Record<string, string> {
  const keyword = values.keyword.trim();
  const maxWage = withoutSeparators(values.maxWage);
  return {
    keyword,
    searchType: keyword !== '' && values.searchType !== 'all' ? values.searchType : '',
    dateFrom: values.dateFrom,
    dateTo: values.dateTo,
    wageType: maxWage !== '' && values.wageType === 'HOURLY' ? 'HOURLY' : '',
    maxWage,
  };
}

export function chipsOf(applied: Applied): Chip[] {
  const { keyword, searchType, dateFrom, dateTo, wageType, maxWage } = filterValuesOf(applied);
  const chips: Chip[] = [];
  if (keyword !== '') {
    const scope = SEARCH_SCOPES.find(({ value }) => value !== 'all' && value === searchType)?.label;
    chips.push({
      text: `${scope ?? '검색어'}: ${keyword}`,
      changes: { keyword: null, searchType: null },
    });
  }
  if (dateFrom !== '' || dateTo !== '') {
    const period =
      dateTo === ''
        ? `${dateFrom}부터`
        : dateFrom === ''
          ? `${dateTo}까지`
          : `${dateFrom} ~ ${dateTo}`;
    chips.push({ text: `날짜: ${period}`, changes: { dateFrom: null, dateTo: null } });
  }
  if (maxWage !== '') {
    chips.push({
      text: `${desiredPayLabel(wageType)}: ${formatWon(Number(maxWage))} 이하`,
      changes: { maxWage: null, wageType: null },
    });
  }
  return chips;
}
