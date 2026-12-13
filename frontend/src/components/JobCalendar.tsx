import { useEffect, useId, useRef } from 'react';
import { DayPicker, type DayButtonProps } from 'react-day-picker';
import { ko } from 'react-day-picker/locale';
import { addDays, todayKst } from '../lib/date';
import { LIMITS } from '../lib/limits';
import { LABEL, TRANSITION } from './styles';

type JobCalendarProps = {
  name?: string;
  label?: string;
  selected: readonly string[];
  onChange: (dates: string[]) => void;
  disabled?: boolean;
  error?: string;
};

function dateOf(isoDate: string): Date {
  const [year = 0, month = 1, day = 1] = isoDate.split('-').map(Number);
  return new Date(year, month - 1, day);
}

function isoOf(date: Date): string {
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${date.getFullYear()}-${month}-${day}`;
}

function dayClass({ selected, disabled, today }: DayButtonProps['modifiers']): string {
  return [
    `h-10 w-10 rounded-xl text-sm hover:bg-tint ${TRANSITION}`,
    selected ? 'bg-accent font-semibold text-white' : '',
    disabled ? 'cursor-not-allowed text-text-muted opacity-50' : '',
    today ? 'ring-1 ring-border' : '',
  ].join(' ');
}

function CalendarDayButton({ day, modifiers, ...rest }: DayButtonProps) {
  const ref = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (modifiers.focused) {
      ref.current?.focus();
    }
  }, [modifiers.focused]);
  return (
    <button
      {...rest}
      ref={ref}
      aria-label={day.isoDate}
      aria-pressed={modifiers.selected}
      aria-disabled={modifiers.disabled || undefined}
      className={dayClass(modifiers)}
    />
  );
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
  const last = addDays(today, LIMITS.WORK_DATE_RANGE_DAYS);
  const sorted = [...selected].sort();
  const full = sorted.length >= LIMITS.WORK_DATES_MAX;
  const invalid = error !== undefined && error !== '';

  function unavailable(date: Date): boolean {
    const iso = isoOf(date);
    return disabled || iso <= today || iso > last || (full && !sorted.includes(iso));
  }

  return (
    <fieldset
      name={name}
      tabIndex={-1}
      aria-describedby={invalid ? `${id}-error` : undefined}
      aria-invalid={invalid || undefined}
    >
      <legend className={LABEL}>{label}</legend>
      <div className="grid gap-4 sm:grid-cols-[auto_1fr]">
        <DayPicker
          mode="multiple"
          locale={ko}
          today={dateOf(today)}
          startMonth={dateOf(today)}
          endMonth={dateOf(last)}
          defaultMonth={dateOf(sorted[0] ?? today)}
          selected={sorted.map(dateOf)}
          onSelect={(dates) => onChange((dates ?? []).map(isoOf).sort())}
          disabled={unavailable}
          labels={{ labelNext: () => '다음 달', labelPrevious: () => '이전 달' }}
          components={{ DayButton: CalendarDayButton }}
          classNames={{
            root: 'relative w-fit',
            months: 'flex flex-col',
            nav: 'absolute right-0 top-0 flex gap-1',
            button_previous: 'h-8 w-8 rounded-xl hover:bg-tint',
            button_next: 'h-8 w-8 rounded-xl hover:bg-tint',
            chevron: 'mx-auto h-4 w-4 fill-current',
            month_caption: 'flex h-8 items-center text-sm font-semibold text-text',
            weekday: 'h-8 w-10 text-xs font-medium text-text-muted',
          }}
        />
        <div>
          <p id={`${id}-list`} className="text-sm font-medium text-text-sub">
            선택한 날짜 ({sorted.length})
          </p>
          <ul aria-labelledby={`${id}-list`} className="mt-2 flex flex-col gap-2">
            {sorted.map((date) => (
              <li
                key={date}
                className="flex items-center justify-between rounded-xl bg-bg px-4 py-2 text-sm tabular-nums"
              >
                {date}
                <button
                  type="button"
                  aria-label={`${date} 빼기`}
                  disabled={disabled}
                  className="rounded-xl px-2 text-text-sub hover:bg-tint disabled:cursor-not-allowed disabled:opacity-50"
                  onClick={() => onChange(sorted.filter((value) => value !== date))}
                >
                  ×
                </button>
              </li>
            ))}
          </ul>
        </div>
      </div>
      {invalid && (
        <p id={`${id}-error`} className="mt-2 text-sm text-danger">
          {error}
        </p>
      )}
    </fieldset>
  );
}
