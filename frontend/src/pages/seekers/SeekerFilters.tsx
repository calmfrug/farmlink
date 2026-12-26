import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { useState, type FormEvent } from 'react';
import { flushSync } from 'react-dom';
import { AppliedChips } from '../../components/AppliedChips';
import { Button } from '../../components/Button';
import { CodeFilterError } from '../../components/CodeFilter';
import { MultiChips } from '../../components/FilterChips';
import { Input } from '../../components/Input';
import { PayTypeField } from '../../components/PayTypeField';
import { Select } from '../../components/Select';
import { LIMITS } from '../../lib/limits';
import { codesOf, type DateFieldErrors } from '../../lib/listParams';
import { useForm } from '../../lib/useForm';
import { dateRangeRule, maxWageRule, validate, type Rules } from '../../lib/validation';
import { desiredPayLabel } from '../../lib/workTime';
import {
  chipsOf,
  CODE_KEYS,
  CODE_LABELS,
  filterValuesOf,
  SEARCH_SCOPES,
  type Chip,
  type CodeFilters,
  type CodeKey,
  type FilterValues,
} from './seekerSearchFilters';

const CONDITIONS_ID = 'seeker-search-conditions';
const FILTER_RULES: Rules<FilterValues> = { maxWage: [maxWageRule] };

export function SeekerFilters({
  codes,
  applied,
  urlRangeError,
  serverErrors,
  onSearch,
  onCodes,
  onRemoveChip,
  onReset,
}: {
  codes: CodeFilters;
  applied: Readonly<Record<string, string>>;
  urlRangeError: string | null;
  serverErrors: DateFieldErrors;
  onSearch: (values: FilterValues) => void;
  onCodes: (key: CodeKey, next: string[], values: FilterValues | null) => void;
  onRemoveChip: (chip: Chip) => void;
  onReset: () => void;
}) {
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
  }
  const chips = chipsOf(applied);

  function changeDate(key: 'dateFrom' | 'dateTo', value: string): void {
    form.change(key, value);
    setRangeError(null);
  }

  function clearInputs(): void {
    form.reset();
    setRangeError(null);
  }

  function checkValues(): boolean {
    const message = dateRangeRule(form.values.dateFrom, form.values.dateTo);
    setRangeError(message);
    form.blur('maxWage');
    const valid = message === null && Object.keys(validate(form.values, FILTER_RULES)).length === 0;
    if (!valid) {
      flushSync(() => setOpen(true));
    }
    return valid;
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (checkValues()) {
      onSearch(form.values);
    } else {
      form.validateForSubmit(element);
    }
  }

  function changeCodes(key: CodeKey, next: string[]): void {
    onCodes(key, next, checkValues() ? form.values : null);
  }

  return (
    <form className="seeker-filters" noValidate onSubmit={submit}>
      <section className="seeker-keyword" aria-label="검색">
        <Input
          label="검색어"
          name="keyword"
          type="search"
          maxLength={LIMITS.KEYWORD_MAX}
          value={form.values.keyword}
          onChange={(event) => form.change('keyword', event.target.value)}
        />
        <Button type="submit" size="lg">
          검색
        </Button>
      </section>
      <section className="filter-row" aria-label="필터">
        {CODE_KEYS.map((key) => (
          <MultiChips
            key={key}
            label={CODE_LABELS[key]}
            options={codes[key].options}
            selected={codesOf(applied[key])}
            onChange={(next) => changeCodes(key, next)}
          />
        ))}
        <Button
          variant="secondary"
          size="sm"
          aria-expanded={open}
          aria-controls={CONDITIONS_ID}
          onClick={() => setOpen((current) => !current)}
        >
          {chips.length > 0 ? `검색 조건 ${chips.length}` : '검색 조건'}
        </Button>
      </section>
      <CodeFilterError
        filters={CODE_KEYS.map((key) => ({
          label: CODE_LABELS[key],
          filter: codes[key],
          appliedCount: codesOf(applied[key]).length,
          onClear: () => changeCodes(key, []),
        }))}
      />
      <fieldset id={CONDITIONS_ID} className="card seeker-conditions" hidden={!open}>
        <VisuallyHidden as="legend">검색 조건</VisuallyHidden>
        <Select
          label="검색 범위"
          name="searchType"
          value={form.values.searchType}
          onChange={(event) => form.change('searchType', event.target.value)}
        >
          {SEARCH_SCOPES.map((scope) => (
            <option key={scope.value} value={scope.value}>
              {scope.label}
            </option>
          ))}
        </Select>
        <Input
          label="날짜 시작"
          name="dateFrom"
          type="date"
          value={form.values.dateFrom}
          onChange={(event) => changeDate('dateFrom', event.target.value)}
          error={serverErrors.dateFrom}
        />
        <Input
          label="날짜 종료"
          name="dateTo"
          type="date"
          value={form.values.dateTo}
          onChange={(event) => changeDate('dateTo', event.target.value)}
          error={rangeError ?? serverErrors.dateTo}
        />
        <PayTypeField
          label="희망 급여"
          name="wageType"
          value={form.values.wageType}
          onChange={(next) => form.change('wageType', next)}
        />
        <Input
          label={`${desiredPayLabel(form.values.wageType)}(원 이하)`}
          name="maxWage"
          inputMode="numeric"
          value={form.values.maxWage}
          onChange={(event) => form.change('maxWage', event.target.value)}
          onBlur={() => form.blur('maxWage')}
          error={form.errors.maxWage}
        />
      </fieldset>
      {(Object.keys(applied).length > 0 || open) && (
        <AppliedChips
          chips={chips}
          onRemove={(chip) => {
            clearInputs();
            onRemoveChip(chip);
          }}
        >
          <Button
            variant="ghost"
            size="sm"
            onClick={() => {
              clearInputs();
              setOpen(false);
              onReset();
            }}
          >
            초기화
          </Button>
        </AppliedChips>
      )}
    </form>
  );
}
