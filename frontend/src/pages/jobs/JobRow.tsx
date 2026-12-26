import type { JobCard } from '../../api/hooks/useJobs';
import { Pay } from '../../components/Pay';
import { Rating } from '../../components/Rating';
import { Row } from '../../components/RowList';
import { Seats } from '../../components/Seats';
import { formatWon } from '../../lib/format';
import { durationOf, workTimeOf } from '../../lib/workTime';
import { dayOfMonth, monthOf } from '../../lib/date';

const FULL = '마감, 대기 지원 가능';

function workDaysOf({ firstWorkDate, workDayCount }: JobCard): string {
  const first = `${monthOf(firstWorkDate)}월 ${dayOfMonth(firstWorkDate)}일`;
  return workDayCount >= 2 ? `${first} 외 ${workDayCount - 1}일` : first;
}

export function JobRow({ job, day }: { job: JobCard; day: string | null }) {
  return (
    <Row
      title={job.title}
      level={2}
      to={day === null ? `/jobs/${job.id}` : `/jobs/${job.id}?date=${day}`}
      note={[
        job.regionName,
        ...(typeof job.distanceKm === 'number' ? [`${job.distanceKm.toFixed(1)}km`] : []),
        job.posterName,
        ...(typeof job.posterAvgRating === 'number'
          ? [<Rating key="rating" value={job.posterAvgRating} />]
          : []),
      ]}
      middle={
        <>
          {day === null && <p>{workDaysOf(job)}</p>}
          <strong>{workTimeOf(job)}</strong>
          {typeof job.workMinutes === 'number' && <p>{durationOf(job.workMinutes)}</p>}
        </>
      }
      end={
        <>
          <Pay job={job} />
          <p className="row-note">
            {typeof job.hourlyWage === 'number' && <b>하루 {formatWon(job.dailyWage)}</b>}
            <Seats
              remaining={(day === null ? null : job.remainingOnDate) ?? job.remainingHeadcount}
              whenFull={FULL}
            />
          </p>
        </>
      }
    />
  );
}
