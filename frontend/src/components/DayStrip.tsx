import { useEffect, useRef } from 'react';
import { addDays, dayOfMonth, todayKst, weekdayOf } from '../lib/date';
import { DayButton, type DayPickerProps } from './DayButton';

const DAYS_SHOWN = 14;

export function DayStrip({ selected, counts, onChange }: DayPickerProps) {
  const today = todayKst();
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
      {Array.from({ length: DAYS_SHOWN }, (_, index) => addDays(today, index)).map((date) => (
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
