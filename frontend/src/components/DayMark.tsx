import { dayOfMonth, monthOf, weekdayOf } from '../lib/date';

export function DayMark({ date }: { date: string }) {
  return (
    <time className="day-mark" dateTime={date} aria-hidden="true">
      <small>{monthOf(date)}월</small>
      <b>{dayOfMonth(date)}</b>
      <small>{weekdayOf(date)}</small>
    </time>
  );
}
