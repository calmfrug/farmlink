import { Calendar } from '@astryxdesign/core/Calendar';
import { FieldStatus } from '@astryxdesign/core/FieldStatus';
import { Grid } from '@astryxdesign/core/Grid';
import { List, ListItem } from '@astryxdesign/core/List';
import { Text } from '@astryxdesign/core/Text';
import { useId, useState } from 'react';
import { addDays, todayKst } from '../lib/date';
import { LIMITS } from '../lib/limits';
import { Button } from './Button';
import { isISODate } from './isoDate';

type JobCalendarProps = {
  name?: string;
  label?: string;
  selected: readonly string[];
  onChange: (dates: string[]) => void;
  disabled?: boolean;
  error?: string;
};

function isoOf(date: Date): string {
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${date.getFullYear()}-${month}-${day}`;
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
  const [last, setLast] = useState<string | null>(null);
  const [focus, setFocus] = useState<string | undefined>(() => [...selected].sort()[0]);
  const today = todayKst();
  const tomorrow = addDays(today, 1);
  const rangeEnd = addDays(today, LIMITS.WORK_DATE_RANGE_DAYS);
  const sorted = [...selected].sort();
  const invalid = error !== undefined && error !== '';
  const full = sorted.length >= LIMITS.WORK_DATES_MAX;

  function toggle(date: string): void {
    if (sorted.includes(date)) {
      setLast(null);
      onChange(sorted.filter((value) => value !== date));
      return;
    }
    setLast(date);
    onChange([...sorted, date].sort());
  }

  return (
    <fieldset
      name={name}
      tabIndex={-1}
      aria-describedby={invalid ? `${id}-error` : undefined}
      aria-invalid={invalid || undefined}
    >
      <legend>
        <Text weight="medium">{label}</Text>
      </legend>
      <Grid columns={{ minWidth: 240 }} gap={4} align="start">
        <Calendar
          aria-label={`${label} 달력`}
          value={isISODate(last) && sorted.includes(last) ? last : null}
          focusDate={isISODate(focus) ? focus : undefined}
          onFocusDateChange={setFocus}
          min={isISODate(tomorrow) ? tomorrow : undefined}
          max={isISODate(rangeEnd) ? rangeEnd : undefined}
          dateConstraints={[(date) => !disabled && (!full || sorted.includes(isoOf(date)))]}
          onChange={toggle}
        />
        <List header={`선택한 날짜 (${sorted.length})`}>
          {sorted.map((date) => (
            <ListItem
              key={date}
              label={date}
              endContent={
                <Button
                  variant="ghost"
                  size="sm"
                  aria-label={`${date} 빼기`}
                  disabled={disabled}
                  onClick={() => toggle(date)}
                >
                  ✕
                </Button>
              }
            />
          ))}
        </List>
      </Grid>
      {invalid && (
        <FieldStatus id={`${id}-error`} type="error" variant="detached" message={error} />
      )}
    </fieldset>
  );
}
