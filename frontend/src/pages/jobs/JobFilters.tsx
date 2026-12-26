import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { MapPin } from 'lucide-react';
import { useState, type FormEvent, type ReactNode } from 'react';
import { flushSync } from 'react-dom';
import { Link, useLocation } from 'react-router-dom';
import { AppliedChips } from '../../components/AppliedChips';
import { Button } from '../../components/Button';
import { CodeFilterError } from '../../components/CodeFilter';
import { MultiChips } from '../../components/FilterChips';
import { Input } from '../../components/Input';
import { MenuSelect } from '../../components/MenuSelect';
import { Select } from '../../components/Select';
import { LIMITS } from '../../lib/limits';
import { codesOf, type DateFieldErrors } from '../../lib/listParams';
import { useForm } from '../../lib/useForm';
import { dateRangeRule, minWageRule, validate, type Rules } from '../../lib/validation';
import {
  CODE_LABELS,
  conditionCountOf,
  DEFAULT_RADIUS,
  filterValuesOf,
  RADIUS_OPTIONS,
  SEARCH_SCOPES,
  WAGE_TYPES,
  type Chip,
  type CodeFilters,
  type CodeKey,
  type FilterValues,
} from './jobSearchFilters';

const CONDITIONS_ID = 'job-search-conditions';
const CODE_KEYS: readonly CodeKey[] = ['cropCode', 'workTypeCode', 'regionCode'];
const RADII = RADIUS_OPTIONS.map((value) => ({ value, label: `${value}km` }));
const FILTER_RULES: Rules<FilterValues> = { minWage: [minWageRule] };

export function BasePointLogin() {
  const { pathname, search } = useLocation();
  return (
    <Link className="base-point-login" to={`/login?next=${encodeURIComponent(pathname + search)}`}>
      <MapPin size={20} aria-hidden="true" />
      로그인하고 가까운 공고 찾기
    </Link>
  );
}

export function BasePointFields({
  radius,
  hasPoint,
  locating,
  onLocate,
  onPickOnMap,
  onRadius,
}: {
  radius: string | undefined;
  hasPoint: boolean;
  locating: boolean;
  onLocate: () => void;
  onPickOnMap: () => void;
  onRadius: (radius: string) => void;
}) {
  return (
    <section className="filter-row" aria-label="기준 위치">
      {hasPoint && (
        <MenuSelect
          label="반경"
          value={RADIUS_OPTIONS.find((option) => option === radius) ?? DEFAULT_RADIUS}
          options={RADII}
          icon={<MapPin size={18} aria-hidden="true" />}
          onChange={onRadius}
        />
      )}
      <Button variant="secondary" size="sm" disabled={locating} onClick={onLocate}>
        {locating ? '위치 확인 중' : '내 위치에서 찾기'}
      </Button>
      <Button variant="secondary" size="sm" onClick={onPickOnMap}>
        지도에서 위치 고르기
      </Button>
    </section>
  );
}

type JobFiltersProps = {
  isGuest: boolean;
  codes: CodeFilters;
  applied: Readonly<Record<string, string>>;
  chips: readonly Chip[];
  canReset: boolean;
  urlRangeError: string | null;
  serverErrors: DateFieldErrors;
  onSearch: (values: FilterValues) => void;
  onPick: (key: CodeKey | 'wageType', next: string, values: FilterValues | null) => void;
  onRemoveChip: (chip: Chip) => void;
  onReset: () => void;
};

export function JobFilters({
  isGuest,
  codes,
  applied,
  chips,
  canReset,
  urlRangeError,
  serverErrors,
  onSearch,
  onPick,
  onRemoveChip,
  onReset,
}: JobFiltersProps): ReactNode {
  const initial = filterValuesOf(applied);
  const form = useForm(initial, FILTER_RULES);
  const [rangeError, setRangeError] = useState(urlRangeError);
  const errorKey = `${urlRangeError ?? ''} ${Object.values(serverErrors).join(' ')}`.trim();
  const [open, setOpen] = useState(errorKey !== '');
  const [seenErrorKey, setSeenErrorKey] = useState(errorKey);
  if (seenErrorKey !== errorKey) {
    setSeenErrorKey(errorKey);
    if (errorKey !== '') {
      setOpen(true);
    }
  }
  const initialKey = JSON.stringify(initial);
  const [seenKey, setSeenKey] = useState(initialKey);
  if (seenKey !== initialKey) {
    setSeenKey(initialKey);
    form.reset();
    setRangeError(urlRangeError);
    if (urlRangeError !== null) {
      setOpen(true);
    }
  }
  const conditionCount = conditionCountOf(applied);

  function changeDate(key: 'dateFrom' | 'dateTo', value: string): void {
    form.change(key, value);
    setRangeError(null);
  }

  function removeChip(chip: Chip): void {
    form.reset();
    setRangeError(null);
    onRemoveChip(chip);
  }

  function reset(): void {
    form.reset();
    setRangeError(null);
    setOpen(false);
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

  function pick(key: CodeKey | 'wageType', next: string): void {
    const message = dateRangeRule(form.values.dateFrom, form.values.dateTo);
    setRangeError(message);
    form.blur('minWage');
    if (message === null && Object.keys(validate(form.values, FILTER_RULES)).length === 0) {
      onPick(key, next, form.values);
      return;
    }
    flushSync(() => setOpen(true));
    onPick(key, next, null);
  }

  return (
    <form className="job-filters" noValidate onSubmit={submit}>
      <section className="filter-row" aria-label="필터">
        <MenuSelect
          label="급여"
          value={WAGE_TYPES.find(({ value }) => value === applied.wageType)?.value ?? 'all'}
          options={WAGE_TYPES}
          format={({ value, label }) => (value === 'all' ? '급여' : label)}
          onChange={(next) => pick('wageType', next === 'all' ? '' : next)}
        />
        {CODE_KEYS.map((key) => (
          <MultiChips
            key={key}
            label={CODE_LABELS[key]}
            options={codes[key].options}
            selected={codesOf(applied[key])}
            onChange={(next) => pick(key, next.join(','))}
          />
        ))}
        <Button
          variant="secondary"
          size="sm"
          aria-expanded={open}
          aria-controls={CONDITIONS_ID}
          onClick={() => setOpen((current) => !current)}
        >
          {conditionCount > 0 ? `검색 조건 ${conditionCount}` : '검색 조건'}
        </Button>
      </section>
      <CodeFilterError
        filters={CODE_KEYS.map((key) => ({
          label: CODE_LABELS[key],
          filter: codes[key],
          appliedCount: codesOf(applied[key]).length,
          onClear: () => pick(key, ''),
        }))}
      />
      <fieldset id={CONDITIONS_ID} className="card job-conditions" hidden={!open}>
        <VisuallyHidden as="legend">검색 조건</VisuallyHidden>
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
        <Input
          label="검색어"
          name="keyword"
          type="search"
          size="medium"
          maxLength={LIMITS.KEYWORD_MAX}
          value={form.values.keyword}
          onChange={(event) => form.change('keyword', event.target.value)}
        />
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
          label="최소 하루 급여"
          name="minWage"
          inputMode="numeric"
          size="medium"
          value={form.values.minWage}
          onChange={(event) => form.change('minWage', event.target.value)}
          onBlur={() => form.blur('minWage')}
          error={form.errors.minWage}
        />
        <Button type="submit">검색</Button>
      </fieldset>
      {(chips.length > 0 || canReset || open) && (
        <AppliedChips chips={chips} onRemove={removeChip}>
          <Button variant="ghost" size="sm" onClick={reset}>
            초기화
          </Button>
        </AppliedChips>
      )}
    </form>
  );
}
