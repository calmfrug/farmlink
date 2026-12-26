import type { JobCard } from '../../api/hooks/useJobs';
import { Pay } from '../../components/Pay';
import { Rating } from '../../components/Rating';
import { Row } from '../../components/RowList';
import { Seats } from '../../components/Seats';
import { formatWon } from '../../lib/format';
import { durationOf, workTimeOf } from '../../lib/workTime';
import { dayOfMonth, formatMonthDay, monthOf, weekdayOf } from '../../lib/date';

const FULL = '마감, 대기 지원 가능';

function workDaysOf({ firstWorkDate, workDayCount }: JobRowJob): string {
  const first = `${monthOf(firstWorkDate)}월 ${dayOfMonth(firstWorkDate)}일`;
  return workDayCount >= 2 ? `${first} 외 ${workDayCount - 1}일` : first;
}

function firstDayOf({ firstWorkDate }: JobRowJob): string {
  return `${formatMonthDay(firstWorkDate)} ${weekdayOf(firstWorkDate)}`;
}

export type JobRowJob = Pick<
  JobCard,
  | 'title'
  | 'regionName'
  | 'distanceKm'
  | 'posterName'
  | 'posterAvgRating'
  | 'startTime'
  | 'endTime'
  | 'workMinutes'
  | 'dailyWage'
  | 'hourlyWage'
  | 'firstWorkDate'
  | 'workDayCount'
  | 'remainingHeadcount'
  | 'remainingOnDate'
> & { id: number | null };

type JobRowProps = { job: JobRowJob; day: string | null; isOnLanding?: boolean };

function linkOf(id: number | null, day: string | null): string | undefined {
  if (id === null) {
    return undefined;
  }
  return day === null ? `/jobs/${id}` : `/jobs/${id}?date=${day}`;
}

export function JobRow({ job, day, isOnLanding = false }: JobRowProps) {
  const details = [
    ...(typeof job.workMinutes === 'number' ? [durationOf(job.workMinutes)] : []),
    ...(isOnLanding && job.workDayCount >= 2 ? [`작업일 ${job.workDayCount}일`] : []),
  ];
  return (
    <Row
      title={job.title}
      level={isOnLanding ? 3 : 2}
      to={linkOf(job.id, day)}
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
          {day === null && !isOnLanding && <p>{workDaysOf(job)}</p>}
          <strong>
            {isOnLanding && <small>{firstDayOf(job)} </small>}
            {workTimeOf(job)}
          </strong>
          {details.length > 0 && (
            <p className="row-note">
              {details.map((detail) => (
                <b key={detail}>{detail}</b>
              ))}
            </p>
          )}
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
