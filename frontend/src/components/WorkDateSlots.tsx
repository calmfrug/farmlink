import { Link } from 'react-router-dom';
import type { components } from '../api/schema';
import { formatDay, formatMonthDay, weekdayOf } from '../lib/date';
import { SeatBar } from './SeatBar';

type DateSlot = components['schemas']['DateSlot'];
type SlotsProps = { slots: readonly DateSlot[]; headcount: number };

function shortDayOf(date: string): string {
  return `${formatMonthDay(date)} ${weekdayOf(date)}`;
}

function pendingOf({ pendingCount }: DateSlot): number {
  return pendingCount ?? 0;
}

function slotName(slot: DateSlot, headcount: number): string {
  const pending = pendingOf(slot);
  return [
    formatDay(slot.workDate),
    `${headcount}명 중 ${slot.acceptedCount}명 수락`,
    ...(pending > 0 ? [`답할 지원 ${pending}건`] : []),
  ].join(', ');
}

export function SlotLinks({
  slots,
  headcount,
  linkOf,
}: SlotsProps & { linkOf: (date: string) => string }) {
  return (
    <ul className="slot-links" aria-label="작업일별 모집 현황">
      {slots.map((slot) => (
        <li key={slot.workDate}>
          <Link to={linkOf(slot.workDate)} aria-label={slotName(slot, headcount)}>
            <b>{shortDayOf(slot.workDate)}</b>
            <SeatBar filled={slot.acceptedCount} total={headcount} />
            <small>{slot.remaining > 0 ? `${slot.remaining}명 더` : '다 찼어요'}</small>
          </Link>
        </li>
      ))}
    </ul>
  );
}

export function SlotButtons({
  slots,
  headcount,
  selected,
  onChange,
}: SlotsProps & { selected: string | null; onChange: (date: string | null) => void }) {
  return (
    <div className="slot-buttons" role="group" aria-label="작업일">
      <button type="button" aria-pressed={selected === null} onClick={() => onChange(null)}>
        <b>전체</b>
        <span>{`${slots.length}일`}</span>
      </button>
      {slots.map((slot) => (
        <button
          key={slot.workDate}
          type="button"
          aria-pressed={slot.workDate === selected}
          aria-label={slotName(slot, headcount)}
          onClick={() => onChange(slot.workDate)}
        >
          <b>{shortDayOf(slot.workDate)}</b>
          <span>{`${slot.acceptedCount} / ${headcount}명`}</span>
          {pendingOf(slot) > 0 && <em>{`답할 지원 ${pendingOf(slot)}`}</em>}
        </button>
      ))}
    </div>
  );
}
