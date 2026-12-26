import { formatDay, weekdayOf } from '../lib/date';
import { withViewTransition } from '../lib/viewTransition';

export type DayCounts = Readonly<Record<string, number>>;

export type DayPickerProps = {
  selected: string | null;
  counts?: DayCounts;
  onChange: (date: string) => void;
};

type DayButtonProps = DayPickerProps & {
  date: string;
  label: string;
  heading?: string;
  disabled?: boolean;
};

const WEEKEND = new Map([
  ['일', 'day day-sun'],
  ['토', 'day day-sat'],
]);

export function dayClassOf(date: string): string {
  return WEEKEND.get(weekdayOf(date)) ?? 'day';
}

export function DayButton({
  date,
  label,
  heading,
  selected,
  counts,
  disabled = false,
  onChange,
}: DayButtonProps) {
  const count = counts === undefined ? undefined : (counts[date] ?? 0);
  return (
    <button
      type="button"
      className={dayClassOf(date)}
      disabled={disabled}
      aria-pressed={date === selected}
      aria-label={count === undefined ? formatDay(date) : `${formatDay(date)}, 일자리 ${count}개`}
      onClick={() => withViewTransition(() => onChange(date))}
    >
      {heading !== undefined && <small>{heading}</small>}
      <strong>{label}</strong>
      <em>{count !== undefined && count > 0 && `${count}곳`}</em>
    </button>
  );
}
