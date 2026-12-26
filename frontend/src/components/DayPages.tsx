import { ChevronLeft, ChevronRight } from 'lucide-react';
import type { ReactNode } from 'react';
import {
  addDays,
  dayOfMonth,
  daysBetween,
  formatMonthDay,
  monthOf,
  weekdayOf,
  WEEKDAYS,
} from '../lib/date';

const DAYS_SHOWN = 35;

export type DayPage = { first: string; last: string };

export function dayPageOf(today: string, page: number): DayPage {
  const start = addDays(today, -WEEKDAYS.findIndex((day) => day === weekdayOf(today)));
  const first = addDays(start, page * DAYS_SHOWN);
  return { first, last: addDays(first, DAYS_SHOWN - 1) };
}

export function pageNumberOf(today: string, date: string): number {
  return Math.max(0, Math.floor(daysBetween(dayPageOf(today, 0).first, date) / DAYS_SHOWN));
}

export function DayPages({
  label,
  shown: { first, last },
  onMove,
  hasPrevious,
  hasNext = true,
  renderDay,
}: {
  label: string;
  shown: DayPage;
  onMove: (step: number) => void;
  hasPrevious: boolean;
  hasNext?: boolean;
  renderDay: (date: string, label: string) => ReactNode;
}) {
  const days = Array.from({ length: DAYS_SHOWN }, (_, index) => addDays(first, index));
  const firstMonth = monthOf(first);
  const lastMonth = monthOf(last);
  return (
    <div className="day-calendar" role="group" aria-label={label}>
      <div className="day-calendar-head">
        <b aria-live="polite">
          {firstMonth === lastMonth ? `${firstMonth}월` : `${firstMonth}월~${lastMonth}월`}
        </b>
        <button
          type="button"
          aria-label="이전 5주"
          aria-disabled={!hasPrevious}
          onClick={() => hasPrevious && onMove(-1)}
        >
          <ChevronLeft size={20} aria-hidden="true" />
        </button>
        <button
          type="button"
          aria-label="다음 5주"
          aria-disabled={!hasNext}
          onClick={() => hasNext && onMove(1)}
        >
          <ChevronRight size={20} aria-hidden="true" />
        </button>
      </div>
      <div className="day-calendar-week" aria-hidden="true">
        {WEEKDAYS.map((day) => (
          <span key={day}>{day}</span>
        ))}
      </div>
      <div className="day-calendar-days">
        {days.map((date) =>
          renderDay(date, dayOfMonth(date) === 1 ? formatMonthDay(date) : String(dayOfMonth(date))),
        )}
      </div>
    </div>
  );
}
