import { Link } from 'react-router-dom';
import type { SeekerPostSummary } from '../../api/hooks/useSeekerPosts';
import { formatRating } from '../../lib/format';
import { gradeBadge } from '../../lib/labels';
import { Badge } from '../Badge';
import { LINK } from '../styles';

export function SeekerStats({
  seeker,
  nameTo,
}: {
  seeker: SeekerPostSummary['seeker'];
  nameTo?: string;
}) {
  return (
    <p className="flex flex-wrap items-center gap-x-2 text-sm text-fg-neutral">
      {nameTo !== undefined ? (
        <Link to={nameTo} className={`${LINK} font-bold`}>
          {seeker.name}
        </Link>
      ) : (
        <span>{seeker.name}</span>
      )}
      <Badge {...gradeBadge(seeker.gradeCode)} />
      <span className={nameTo !== undefined ? 'basis-full tabular-nums' : 'tabular-nums'}>
        {`평점 ${formatRating(seeker.avgRating)} · 완료 ${seeker.completedCount} · 노쇼 ${seeker.noShowCount90d}`}
      </span>
    </p>
  );
}
