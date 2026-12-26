import type { SeekerPostSummary } from '../../api/hooks/useSeekerPosts';
import { formatWon } from '../../lib/format';
import { desiredPayLabel } from '../../lib/workTime';

export function DesiredPay({
  post: { desiredWage, desiredWageType },
}: {
  post: Pick<SeekerPostSummary, 'desiredWage' | 'desiredWageType'>;
}) {
  return (
    <strong className="pay">
      <small>{desiredPayLabel(desiredWageType)}</small> {formatWon(desiredWage)}
    </strong>
  );
}
