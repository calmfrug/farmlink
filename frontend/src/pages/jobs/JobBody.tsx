import { Clock, Images, MapPin, Sprout, Users } from 'lucide-react';
import { useState, type ReactNode } from 'react';
import type { JobDetail } from '../../api/hooks/useJobs';
import { ButtonLink } from '../../components/ButtonLink';
import { GradeToken } from '../../components/GradeToken';
import { Lines } from '../../components/Lines';
import { JobMap } from '../../components/map/JobMap';
import { Modal } from '../../components/Modal';
import { Pay } from '../../components/Pay';
import { Rating } from '../../components/Rating';
import { StatusTag } from '../../components/StatusTag';
import { formatWon } from '../../lib/format';
import { BLINDED, isBlinded, JOB_STATUS } from '../../lib/labels';
import { usePageTitle } from '../../lib/pageTitle';
import { durationOf, workTimeOf } from '../../lib/workTime';

const PHOTOS_TITLE = '농가가 올린 사진';

export function JobSection({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section aria-label={title}>
      <h2>{title}</h2>
      {children}
    </section>
  );
}

export function JobHead({ job, isOwner }: { job: JobDetail; isOwner: boolean }) {
  usePageTitle(job.title);
  const showsStatus = isOwner || job.status !== 'OPEN';
  return (
    <header className="job-head">
      {(showsStatus || isBlinded(job)) && (
        <p className="job-tags">
          {showsStatus && <StatusTag {...JOB_STATUS[job.status]} />}
          {isBlinded(job) && <StatusTag {...BLINDED} />}
        </p>
      )}
      <h1 className="page-title">{job.title}</h1>
      <p className="job-pay">
        <Pay job={job} />
        {typeof job.hourlyWage === 'number' && <b>하루 {formatWon(job.dailyWage)}</b>}
      </p>
      {isOwner && job.status === 'OPEN' && (
        <ButtonLink to={`/jobs/${job.id}/edit`} variant="secondary">
          수정
        </ButtonLink>
      )}
    </header>
  );
}

function hoursOf({ workMinutes, restMinutes }: JobDetail): string {
  if (typeof workMinutes !== 'number') {
    return '';
  }
  const rest = restMinutes > 0 ? ` (쉬는 시간 ${durationOf(restMinutes)} 빼고)` : '';
  return `, ${durationOf(workMinutes)}${rest}`;
}

export function JobKeyFacts({ job }: { job: JobDetail }) {
  const work = [job.cropName, job.workTypeName, ...(job.workDetail ? [job.workDetail] : [])];
  return (
    <ul className="job-key">
      <li>
        <Clock size={22} aria-hidden="true" />
        <p>
          {workTimeOf(job)}
          {hoursOf(job)}
        </p>
      </li>
      <li>
        <Sprout size={22} aria-hidden="true" />
        <p>{work.join(', ')}</p>
      </li>
      <li>
        <Users size={22} aria-hidden="true" />
        <p>하루 {job.headcount}명 모집</p>
      </li>
      <li>
        <MapPin size={22} aria-hidden="true" />
        <p>{job.regionName}</p>
      </li>
      {job.files.length > 0 && (
        <li>
          <Images size={22} aria-hidden="true" />
          <JobPhotosButton job={job} />
        </li>
      )}
    </ul>
  );
}

export function JobPhotosButton({ job }: { job: JobDetail }) {
  const [open, setOpen] = useState(false);
  if (job.files.length === 0) {
    return null;
  }
  return (
    <>
      <button type="button" className="photos-button" onClick={() => setOpen(true)}>
        {`${PHOTOS_TITLE} ${job.files.length}장 보기`}
      </button>
      {open && (
        <Modal title={PHOTOS_TITLE} cancelLabel="닫기" onClose={() => setOpen(false)}>
          <ul className="job-photos">
            {job.files.map((file, index) => (
              <li key={file.id}>
                <img
                  src={`/api/files/${file.id}`}
                  alt={`${job.title} 사진 ${index + 1}`}
                  loading="lazy"
                />
              </li>
            ))}
          </ul>
        </Modal>
      )}
    </>
  );
}

export function JobPlace({ job, note }: { job: JobDetail; note?: string }) {
  return (
    <JobSection title="일하는 곳">
      <p>{job.address}</p>
      {note !== undefined && <p className="sub">{note}</p>}
      <JobMap job={job} />
    </JobSection>
  );
}

export function JobDescription({ text }: { text: string }) {
  return (
    <JobSection title="하는 일">
      <Lines text={text} />
    </JobSection>
  );
}

export function JobPoster({ job, showsProfile }: { job: JobDetail; showsProfile: boolean }) {
  const { poster } = job;
  return (
    <JobSection title="구인자">
      <article className="job-poster">
        <h3>
          {poster.name} <GradeToken code={poster.gradeCode} />
        </h3>
        <p className="sub">
          {typeof poster.avgRating === 'number' && <Rating value={poster.avgRating} />}{' '}
          {`완료 ${poster.completedCount ?? 0}건`}
        </p>
        {showsProfile && (
          <ButtonLink to={`/members/${poster.id}`} variant="secondary">
            프로필 보기
          </ButtonLink>
        )}
      </article>
    </JobSection>
  );
}
