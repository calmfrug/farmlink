import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import type { components } from '../../api/schema';
import { GradeToken } from '../../components/GradeToken';
import { Rating } from '../../components/Rating';

type Person = components['schemas']['ApplicationApplicantSummary'];

export function PersonName({ person }: { person: Pick<Person, 'id' | 'name' | 'gradeCode'> }) {
  return (
    <>
      <Link to={`/members/${person.id}`}>{person.name}</Link>{' '}
      {person.gradeCode != null && <GradeToken code={person.gradeCode} />}
    </>
  );
}

export function personNotesOf({
  avgRating,
  completedCount,
  noShowCount90d,
}: Pick<Person, 'avgRating' | 'completedCount' | 'noShowCount90d'>): ReactNode[] {
  return [
    ...(typeof avgRating === 'number' ? [<Rating key="rating" value={avgRating} />] : []),
    `${completedCount ?? 0}번 일함`,
    ...(noShowCount90d != null && noShowCount90d > 0
      ? [
          <strong key="noShow" className="no-shows">
            노쇼 {noShowCount90d}번
          </strong>,
        ]
      : []),
  ];
}
