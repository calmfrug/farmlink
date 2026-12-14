import type { CodeOption } from '../../api/hooks/useCodes';
import { formatWon } from '../../lib/format';
import { codesOf } from '../../lib/listParams';

export const SEARCH_SCOPES = [
  { value: 'all', label: '전체' },
  { value: 'title', label: '제목' },
  { value: 'content', label: '내용' },
  { value: 'poster', label: '작성자' },
] as const;

export const SCOPED_TYPES = ['title', 'content', 'poster'] as const;

export type CodeKey = 'regionCode' | 'cropCode' | 'workTypeCode';
export type LoadedCodes = Record<CodeKey, CodeOption[]>;

export const CODE_LABELS: Readonly<Record<CodeKey, string>> = {
  regionCode: '지역',
  cropCode: '작물',
  workTypeCode: '작업 종류',
};

export type FilterValues = Record<
  'dateFrom' | 'dateTo' | 'minWage' | 'keyword' | 'searchType',
  string
>;

export type Chip = { text: string; changes: Readonly<Record<string, string | null>> };

function periodText(from: string, to: string): string {
  if (from !== '' && to !== '') {
    return `작업일: ${from} ~ ${to}`;
  }
  return from !== '' ? `작업일: ${from}부터` : `작업일: ${to}까지`;
}

export function chipsOf(applied: Readonly<Record<string, string>>, codes: LoadedCodes): Chip[] {
  const regions = codesOf(applied.regionCode);
  const chips: Chip[] = regions.map((code) => ({
    text: `${CODE_LABELS.regionCode}: ${codes.regionCode.find((option) => option.code === code)?.codeName ?? code}`,
    changes: { regionCode: regions.filter((other) => other !== code).join(',') || null },
  }));
  const from = applied.dateFrom ?? '';
  const to = applied.dateTo ?? '';
  if (from !== '' || to !== '') {
    chips.push({ text: periodText(from, to), changes: { dateFrom: null, dateTo: null } });
  }
  if (applied.minWage !== undefined) {
    chips.push({
      text: `최소 일당: ${formatWon(Number(applied.minWage))}`,
      changes: { minWage: null },
    });
  }
  return chips;
}

export function queryChangesOf(values: FilterValues): Record<string, string> {
  const keyword = values.keyword.trim();
  const scoped = keyword !== '' && values.searchType !== 'all';
  return {
    keyword,
    searchType: scoped ? values.searchType : '',
    dateFrom: values.dateFrom,
    dateTo: values.dateTo,
    minWage: values.minWage,
  };
}
