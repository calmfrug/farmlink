import { useEffect, useRef } from 'react';
import { addDays, dayOfMonth, daysBetween, todayKst, weekdayOf } from '../lib/date';
import { DayButton, type DayPickerProps } from './DayButton';

const DAYS_SHOWN = 14;
const DAYS_MAX = 42;

function daysShown(today: string, dates: readonly string[]): number {
  const needed = dates.map((date) => daysBetween(today, date) + 1);
  return Math.min(DAYS_MAX, Math.max(DAYS_SHOWN, ...needed));
}

export function DayStrip({ selected, counts, onChange }: DayPickerProps) {
  const today = todayKst();
  const counted = Object.keys(counts ?? {}).filter((date) => (counts?.[date] ?? 0) > 0);
  const shownDays = daysShown(today, selected === null ? counted : [...counted, selected]);
  const strip = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const shown = strip.current;
    const day = shown?.querySelector<HTMLElement>('[aria-pressed="true"]');
    if (shown && day) {
      shown.scrollLeft = day.offsetLeft - (shown.clientWidth - day.offsetWidth) / 2;
    }
  }, [selected]);

  return (
    <div className="day-strip" ref={strip} role="group" aria-label="작업일">
      {Array.from({ length: shownDays }, (_, index) => addDays(today, index)).map((date) => (
        <DayButton
          key={date}
          date={date}
          label={String(dayOfMonth(date))}
          heading={date === today ? '오늘' : weekdayOf(date)}
          selected={selected}
          counts={counts}
          onChange={onChange}
        />
      ))}
    </div>
  );
}
