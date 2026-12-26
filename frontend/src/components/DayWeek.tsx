import { dayOfMonth, todayKst, weekdayOf } from '../lib/date';
import { DayButton, type DayPickerProps } from './DayButton';

export function DayWeek({
  label,
  days,
  selected,
  counts,
  onChange,
}: DayPickerProps & { label: string; days: readonly string[] }) {
  const today = todayKst();
  return (
    <fieldset className="day-week">
      <legend>{label}</legend>
      <div>
        {days.map((date) => (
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
    </fieldset>
  );
}
