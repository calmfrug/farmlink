import { useEffect, useState } from 'react';
import { todayKst } from '../lib/date';
import { DayButton, type DayPickerProps } from './DayButton';
import { DayPages, dayPageOf, pageNumberOf } from './DayPages';

export function DayCalendar({
  selected,
  counts,
  onChange,
  onShow,
}: DayPickerProps & { onShow?: (first: string, last: string) => void }) {
  const today = todayKst();
  const selectedPage = selected === null ? 0 : pageNumberOf(today, selected);
  const [shown, setShown] = useState({ selected, page: selectedPage });
  if (shown.selected !== selected) {
    setShown({ selected, page: selectedPage });
  }
  const { page } = shown;
  const { first, last } = dayPageOf(today, page);
  useEffect(() => onShow?.(first, last), [onShow, first, last]);

  return (
    <DayPages
      label="작업일 달력"
      shown={{ first, last }}
      hasPrevious={page > 0}
      onMove={(step) => setShown({ selected, page: page + step })}
      renderDay={(date, label) => (
        <DayButton
          key={date}
          date={date}
          label={label}
          selected={selected}
          counts={counts}
          disabled={date < today}
          onChange={onChange}
        />
      )}
    />
  );
}
