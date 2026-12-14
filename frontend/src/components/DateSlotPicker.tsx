import type { components } from '../api/schema';
import { formatMonthDay } from '../lib/date';
import { Button } from './Button';

type DateSlot = components['schemas']['DateSlot'];

export type DateSelection = {
  selected: readonly string[];
  onChange: (dates: string[]) => void;
  disableFull?: boolean;
};

type DateSlotPickerProps = {
  label: string;
  dateSlots: readonly DateSlot[];
  headcount: number;
  selection?: DateSelection;
  highlighted?: readonly string[];
  error?: string;
};

function slotText(slot: DateSlot, headcount: number): string {
  const date = formatMonthDay(slot.workDate);
  return slot.remaining === 0
    ? `${date} 마감 ${headcount}/${headcount}명`
    : `${date} 남은 ${slot.remaining}/${headcount}명`;
}

export function DateSlotPicker({
  label,
  dateSlots,
  headcount,
  selection,
  highlighted = [],
  error,
}: DateSlotPickerProps) {
  const choosable = (slot: DateSlot) => selection?.disableFull !== true || slot.remaining > 0;
  const choosableDates = dateSlots.filter(choosable).map((slot) => slot.workDate);
  const allSelected =
    selection !== undefined && choosableDates.every((date) => selection.selected.includes(date));

  function toggle(date: string): void {
    if (selection === undefined) {
      return;
    }
    const next = selection.selected.includes(date)
      ? selection.selected.filter((value) => value !== date)
      : [...selection.selected, date];
    selection.onChange(next.sort());
  }

  return (
    <div role="group" aria-label={label} className="flex flex-col gap-2">
      <div className="flex items-center justify-between">
        <p className="text-sm font-medium text-fg-neutral-subtle">{label}</p>
        {selection !== undefined && (
          <Button
            type="button"
            variant="ghost"
            size="sm"
            onClick={() => selection.onChange(allSelected ? [] : choosableDates)}
          >
            {allSelected ? '전체 해제' : '전체 선택'}
          </Button>
        )}
      </div>
      <ul className="flex flex-col gap-2">
        {dateSlots.map((slot) => (
          <li key={slot.workDate} className="text-sm tabular-nums text-fg-neutral">
            {selection === undefined ? (
              slotText(slot, headcount)
            ) : (
              <label className="flex items-center gap-2">
                <input
                  type="checkbox"
                  checked={selection.selected.includes(slot.workDate)}
                  disabled={!choosable(slot)}
                  onChange={() => toggle(slot.workDate)}
                />
                <span>{slotText(slot, headcount)}</span>
                {highlighted.includes(slot.workDate) && (
                  <span className="text-fg-neutral-muted">일할 수 있는 날</span>
                )}
              </label>
            )}
          </li>
        ))}
      </ul>
      {error !== undefined && error !== '' && <p className="text-sm text-fg-critical">{error}</p>}
    </div>
  );
}
