import type { components } from '../api/schema';
import { formatMonthDay } from '../lib/date';
import { CheckboxList, CheckboxListItem } from '@astryxdesign/core/CheckboxList';
import { List, ListItem } from '@astryxdesign/core/List';
import { VStack } from '@astryxdesign/core/Stack';
import { Text } from '@astryxdesign/core/Text';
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

  if (selection === undefined) {
    return (
      <List header={label} hasDividers>
        {dateSlots.map((slot) => (
          <ListItem key={slot.workDate} label={slotText(slot, headcount)} />
        ))}
      </List>
    );
  }

  return (
    <VStack gap={2}>
      <CheckboxList
        label={label}
        value={[...selection.selected]}
        onChange={(next) => selection.onChange([...next].sort())}
        status={error !== undefined && error !== '' ? { type: 'error', message: error } : undefined}
      >
        {dateSlots.map((slot) => (
          <CheckboxListItem
            key={slot.workDate}
            value={slot.workDate}
            label={slotText(slot, headcount)}
            isDisabled={!choosable(slot)}
            endContent={
              highlighted.includes(slot.workDate) ? (
                <Text type="body" size="sm" color="secondary">
                  일할 수 있는 날
                </Text>
              ) : undefined
            }
          />
        ))}
      </CheckboxList>
      <Button
        variant="ghost"
        size="sm"
        onClick={() => selection.onChange(allSelected ? [] : choosableDates)}
      >
        {allSelected ? '전체 해제' : '전체 선택'}
      </Button>
    </VStack>
  );
}
