import { CheckboxList, CheckboxListItem } from '@astryxdesign/core/CheckboxList';
import type { components } from '../api/schema';
import { formatDay } from '../lib/date';
import { seatsOf } from '../lib/workTime';
import { Button } from './Button';

type DateSlot = Pick<components['schemas']['DateSlot'], 'workDate' | 'remaining'>;

type DateSlotPickerProps = {
  label: string;
  dateSlots: readonly DateSlot[];
  selected: readonly string[];
  onChange: (dates: string[]) => void;
  highlighted?: readonly string[];
};

export function DateSlotPicker({
  label,
  dateSlots,
  selected,
  onChange,
  highlighted = [],
}: DateSlotPickerProps) {
  const openDates = dateSlots.filter((slot) => slot.remaining > 0).map((slot) => slot.workDate);
  const allSelected = openDates.every((date) => selected.includes(date));

  function noteOf({ workDate, remaining }: DateSlot): string {
    return remaining > 0 && highlighted.includes(workDate)
      ? '일할 수 있는 날'
      : seatsOf(remaining, '마감');
  }

  return (
    <section className="work-days">
      <CheckboxList
        label={label}
        value={[...selected]}
        onChange={(next) => onChange([...next].sort())}
      >
        {dateSlots.map((slot) => (
          <CheckboxListItem
            key={slot.workDate}
            value={slot.workDate}
            label={formatDay(slot.workDate)}
            aria-label={`${formatDay(slot.workDate)}, ${noteOf(slot)}`}
            isDisabled={slot.remaining === 0}
            endContent={<span className="sub">{noteOf(slot)}</span>}
          />
        ))}
      </CheckboxList>
      {openDates.length > 1 && (
        <Button variant="ghost" size="sm" onClick={() => onChange(allSelected ? [] : openDates)}>
          {allSelected ? '전체 해제' : '전체 선택'}
        </Button>
      )}
    </section>
  );
}
