import { formatWon } from '../lib/format';
import { payOf, type PaidJob } from '../lib/workTime';

export function Pay({ job }: { job: PaidJob }) {
  const { kind, amount } = payOf(job);
  return (
    <strong className="pay">
      <small>{kind}</small> {formatWon(amount)}
    </strong>
  );
}
