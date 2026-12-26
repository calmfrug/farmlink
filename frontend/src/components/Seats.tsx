import { seatsOf } from '../lib/workTime';

export function Seats({ remaining, whenFull }: { remaining: number; whenFull?: string }) {
  return (
    <span className={remaining === 1 ? 'seats seats-last' : 'seats'}>
      {seatsOf(remaining, whenFull)}
    </span>
  );
}
