import { useState, type ReactNode } from 'react';
import type { JobDetail } from '../../api/hooks/useJobs';
import { Badge } from '../../components/Badge';
import { Button, LinkButton } from '../../components/Button';
import { KakaoMap } from '../../components/map/KakaoMap';
import { PageHeader } from '../../components/PageHeader';
import { ReportModal } from '../../components/ReportModal';
import { CARD as CARD_BASE } from '../../components/styles';
import { formatRating, formatWon } from '../../lib/format';
import { JOB_STATUS, gradeBadge } from '../../lib/labels';

export const CARD = CARD_BASE;

export function Facts({ rows }: { rows: readonly (readonly [label: string, value: ReactNode])[] }) {
  return (
    <dl className="grid grid-cols-[6rem_1fr] gap-x-4 gap-y-2 text-sm">
      {rows.map(([label, value]) => (
        <div key={label} className="contents">
          <dt className="text-fg-neutral-subtle">{label}</dt>
          <dd className="text-fg-neutral">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

export function JobHeading({ job, action }: { job: JobDetail; action?: ReactNode }) {
  return (
    <PageHeader
      title={job.title ?? ''}
      badge={<Badge {...JOB_STATUS[job.status]} />}
      action={action}
    />
  );
}

export function JobInfo({ job, children }: { job: JobDetail; children?: ReactNode }) {
  const files = job.files ?? [];
  return (
    <div className="grid gap-4 sm:grid-cols-[1fr_20rem]">
      <section aria-label="공고 내용" className={`${CARD} flex flex-col gap-6`}>
        {files.length > 0 && (
          <ul className="flex flex-wrap gap-2">
            {files.map((file, index) => (
              <li key={file.id ?? index}>
                <img
                  src={`/api/files/${file.id}`}
                  alt={file.originalName ?? '공고 사진'}
                  className="h-32 w-32 rounded-lg object-cover"
                />
              </li>
            ))}
          </ul>
        )}
        <Facts
          rows={[
            ['지역', job.regionName ?? '-'],
            ['작물', job.cropName ?? '-'],
            ['작업 종류', job.workTypeName ?? '-'],
            ['주소', job.address ?? '-'],
            ['설명', <span className="whitespace-pre-line">{job.description ?? '-'}</span>],
          ]}
        />
        {job.latitude != null && job.longitude != null && (
          <section aria-label="작업 장소 위치" className="flex flex-col gap-2">
            <h2 className="text-sm text-fg-neutral-subtle">작업 장소 위치</h2>
            <KakaoMap
              center={{ lat: job.latitude, lng: job.longitude }}
              level={4}
              marker={{ lat: job.latitude, lng: job.longitude }}
              readOnly
            />
          </section>
        )}
      </section>
      <section aria-label="근무 조건" className={`${CARD} flex flex-col gap-4`}>
        <Facts
          rows={[
            ['남은 인원', `${job.remainingHeadcount ?? 0} / ${job.headcount ?? 0}명`],
            ['일당', formatWon(job.dailyWage ?? 0)],
            ['근무 시간', `${job.startTime ?? '-'} ~ ${job.endTime ?? '-'}`],
            ['작업일', (job.workDates ?? []).join(', ')],
          ]}
        />
        {children}
      </section>
    </div>
  );
}

export function PosterRow({ job, showActions }: { job: JobDetail; showActions: boolean }) {
  const { poster } = job;
  const [reporting, setReporting] = useState(false);
  return (
    <section
      aria-label="구인자"
      className="flex flex-wrap items-center justify-start gap-3 rounded-2xl bg-bg-layer-default p-5 text-sm"
    >
      <span className="text-text-sub">구인자</span>
      <span className="font-semibold text-text">{poster.name ?? '-'}</span>
      <Badge {...gradeBadge(poster.gradeCode)} />
      <span>평점 ★{formatRating(poster.avgRating)}</span>
      <span>완료 {poster.completedCount ?? 0}건</span>
      {showActions && (
        <div className="ml-auto flex items-center gap-2">
          <LinkButton to={`/members/${poster.id}`} variant="outline" size="sm">
            프로필
          </LinkButton>
          <Button variant="outline" size="sm" onClick={() => setReporting(true)}>
            신고하기
          </Button>
        </div>
      )}
      {reporting && (
        <ReportModal targetId={poster.id} jobPostId={job.id} onClose={() => setReporting(false)} />
      )}
    </section>
  );
}
