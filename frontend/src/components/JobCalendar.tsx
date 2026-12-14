import {
  dateOnOrAfter,
  dateOnOrBefore,
  maxSelectionCount,
  type DatePickerDate,
} from '@seed-design/react';
import { useId } from 'react';
import { DatePicker } from '../../seed-design/ui/date-picker';
import { addDays, todayKst } from '../lib/date';
import { LIMITS } from '../lib/limits';
import { Button } from './Button';
import { LABEL } from './styles';

type JobCalendarProps = {
  name?: string;
  label?: string;
  selected: readonly string[];
  onChange: (dates: string[]) => void;
  disabled?: boolean;
  error?: string;
};

function dateOf(isoDate: string): DatePickerDate {
  const [year = 0, month = 1, day = 1] = isoDate.split('-').map(Number);
  return { year, month, day };
}

function isoOf({ year, month, day }: DatePickerDate): string {
  return `${year}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
}

export function JobCalendar({
  name,
  label = '작업일',
  selected,
  onChange,
  disabled = false,
  error,
}: JobCalendarProps) {
  const id = useId();
  const today = todayKst();
  const sorted = [...selected].sort();
  const invalid = error !== undefined && error !== '';

  return (
    <fieldset
      name={name}
      tabIndex={-1}
      aria-describedby={invalid ? `${id}-error` : undefined}
      aria-invalid={invalid || undefined}
    >
      <legend className={LABEL}>{label}</legend>
      <div className="flex flex-col gap-4">
        <DatePicker
          className="max-w-sm"
          selectionMode="multiple"
          locale="ko-KR"
          today={dateOf(today)}
          disabled={disabled}
          value={sorted.map(dateOf)}
          onValueChange={(dates) => onChange(dates.map(isoOf).sort())}
          yearRange={{
            start: dateOf(today).year,
            end: dateOf(addDays(today, LIMITS.WORK_DATE_RANGE_DAYS)).year,
          }}
          constraints={[
            dateOnOrAfter(dateOf(addDays(today, 1))),
            dateOnOrBefore(dateOf(addDays(today, LIMITS.WORK_DATE_RANGE_DAYS))),
            maxSelectionCount(LIMITS.WORK_DATES_MAX),
          ]}
          ariaLabels={{ previousMonth: '이전 달', nextMonth: '다음 달', root: `${label} 달력` }}
        />
        <div>
          <p id={`${id}-list`} className="text-sm font-medium text-fg-neutral-subtle">
            선택한 날짜 ({sorted.length})
          </p>
          <ul aria-labelledby={`${id}-list`} className="mt-2 flex flex-col gap-2">
            {sorted.map((date) => (
              <li
                key={date}
                className="flex items-center justify-between rounded-xl bg-bg-neutral-weak py-1 pl-4 pr-1 text-sm tabular-nums"
              >
                {date}
                <Button
                  variant="ghost"
                  size="sm"
                  aria-label={`${date} 빼기`}
                  disabled={disabled}
                  onClick={() => onChange(sorted.filter((value) => value !== date))}
                >
                  ✕
                </Button>
              </li>
            ))}
          </ul>
        </div>
      </div>
      {invalid && (
        <p id={`${id}-error`} className="mt-2 text-sm text-fg-critical">
          {error}
        </p>
      )}
    </fieldset>
  );
}
