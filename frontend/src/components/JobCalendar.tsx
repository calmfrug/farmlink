import { FieldStatus } from '@astryxdesign/core/FieldStatus';
import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { X } from 'lucide-react';
import { useId, useState } from 'react';
import { addDays, formatDay, formatMonthDay, todayKst, weekdayOf } from '../lib/date';
import { LIMITS } from '../lib/limits';
import { dayClassOf } from './DayButton';
import { DayPages, dayPageOf, pageNumberOf } from './DayPages';

type JobCalendarProps = {
  name?: string;
  label?: string;
  selected: readonly string[];
  onChange: (dates: string[]) => void;
  error?: string;
};

export function JobCalendar({
  name,
  label = '작업일',
  selected,
  onChange,
  error,
}: JobCalendarProps) {
  const id = useId();
  const today = todayKst();
  const rangeEnd = addDays(today, LIMITS.WORK_DATE_RANGE_DAYS);
  const sorted = [...selected].sort();
  const [page, setPage] = useState(() =>
    sorted[0] === undefined ? 0 : pageNumberOf(today, sorted[0]),
  );
  const shown = dayPageOf(today, page);
  const invalid = error !== undefined && error !== '';
  const full = sorted.length >= LIMITS.WORK_DATES_MAX;

  function toggle(date: string): void {
    onChange(
      sorted.includes(date) ? sorted.filter((value) => value !== date) : [...sorted, date].sort(),
    );
  }

  return (
    <fieldset
      className="work-date-field"
      name={name}
      tabIndex={-1}
      aria-describedby={invalid ? `${id}-error` : undefined}
      aria-invalid={invalid || undefined}
    >
      <VisuallyHidden as="legend">{label}</VisuallyHidden>
      <div className="work-date-picker">
        <DayPages
          label={`${label} 달력`}
          shown={shown}
          hasPrevious={page > 0}
          hasNext={shown.last < rangeEnd}
          onMove={(step) => setPage(page + step)}
          renderDay={(date, text) => {
            const picked = sorted.includes(date);
            const disabled = date <= today || date > rangeEnd || (full && !picked);
            return (
              <button
                key={date}
                type="button"
                className={dayClassOf(date)}
                aria-current={date === today ? 'date' : undefined}
                aria-pressed={picked}
                aria-disabled={disabled || undefined}
                aria-label={formatDay(date)}
                onClick={() => !disabled && toggle(date)}
              >
                <strong>{text}</strong>
              </button>
            );
          }}
        />
        <div className="picked-dates">
          <p id={`${id}-picked`}>{`고른 날짜 ${sorted.length}일`}</p>
          <ul aria-labelledby={`${id}-picked`}>
            {sorted.map((date) => (
              <li key={date}>
                {`${formatMonthDay(date)} ${weekdayOf(date)}`}
                <button
                  type="button"
                  aria-label={`${formatDay(date)} 빼기`}
                  onClick={() => toggle(date)}
                >
                  <X size={18} aria-hidden="true" />
                </button>
              </li>
            ))}
          </ul>
        </div>
      </div>
      {invalid && (
        <FieldStatus id={`${id}-error`} type="error" variant="detached" message={error} />
      )}
    </fieldset>
  );
}
