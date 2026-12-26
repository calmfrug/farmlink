import { ChevronLeft, ChevronRight } from 'lucide-react';
import { useEffect, useState } from 'react';
import {
  addDays,
  dayOfMonth,
  daysBetween,
  formatMonthDay,
  monthOf,
  todayKst,
  weekdayOf,
  WEEKDAYS,
} from '../lib/date';
import { DayButton, type DayPickerProps } from './DayButton';

const DAYS_SHOWN = 35;

function pageOf(date: string | null, start: string): number {
  if (date === null) {
    return 0;
  }
  return Math.max(0, Math.floor(daysBetween(start, date) / DAYS_SHOWN));
}

export function DayCalendar({
  selected,
  counts,
  onChange,
  onShow,
}: DayPickerProps & { onShow?: (first: string, last: string) => void }) {
  const today = todayKst();
  const start = addDays(today, -WEEKDAYS.findIndex((day) => day === weekdayOf(today)));
  const [shown, setShown] = useState({ selected, page: pageOf(selected, start) });
  if (shown.selected !== selected) {
    setShown({ selected, page: pageOf(selected, start) });
  }
  const { page } = shown;
  const first = addDays(start, page * DAYS_SHOWN);
  const last = addDays(first, DAYS_SHOWN - 1);
  const days = Array.from({ length: DAYS_SHOWN }, (_, index) => addDays(first, index));
  const firstMonth = monthOf(first);
  const lastMonth = monthOf(last);
  useEffect(() => onShow?.(first, last), [onShow, first, last]);
  const move = (step: number) => setShown({ selected, page: page + step });

  return (
    <div className="day-calendar" role="group" aria-label="작업일 달력">
      <div className="day-calendar-head">
        <b aria-live="polite">
          {firstMonth === lastMonth ? `${firstMonth}월` : `${firstMonth}월~${lastMonth}월`}
        </b>
        <button
          type="button"
          aria-label="이전 5주"
          aria-disabled={page === 0}
          onClick={() => page > 0 && move(-1)}
        >
          <ChevronLeft size={20} aria-hidden="true" />
        </button>
        <button type="button" aria-label="다음 5주" onClick={() => move(1)}>
          <ChevronRight size={20} aria-hidden="true" />
        </button>
      </div>
      <div className="day-calendar-week" aria-hidden="true">
        {WEEKDAYS.map((day) => (
          <span key={day}>{day}</span>
        ))}
      </div>
      <div className="day-calendar-days">
        {days.map((date) => (
          <DayButton
            key={date}
            date={date}
            label={dayOfMonth(date) === 1 ? formatMonthDay(date) : String(dayOfMonth(date))}
            selected={selected}
            counts={counts}
            disabled={date < today}
            onChange={onChange}
          />
        ))}
      </div>
    </div>
  );
}
