import { useState, type ReactNode } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { useApply, useCancelApplication } from '../../api/hooks/useApplications';
import { useJobDetail, type JobDetail } from '../../api/hooks/useJobs';
import type { Me } from '../../auth/AuthContext';
import { useAuth } from '../../auth/useAuth';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { LINK } from '../../components/styles';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { formatRating, formatWon } from '../../lib/format';
import { JOB_STATUS, gradeBadge } from '../../lib/labels';
import { decideApplyButton, viewerOf } from './applyButton';

const JOB_ID = /^[1-9]\d*$/;
const CARD = 'rounded-3xl bg-surface p-6';
const EDITABLE_STATUSES: readonly JobDetail['status'][] = ['PENDING', 'OPEN', 'REJECTED'];

function JobNotFound() {
  return <StatusPage title="공고를 찾을 수 없습니다." link={{ to: '/jobs', label: '목록으로' }} />;
}

function Facts({ rows }: { rows: readonly (readonly [label: string, value: ReactNode])[] }) {
  return (
    <dl className="grid grid-cols-[6rem_1fr] gap-x-4 gap-y-2 text-sm">
      {rows.map(([label, value]) => (
        <div key={label} className="contents">
          <dt className="text-text-sub">{label}</dt>
          <dd className="text-text">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

function CancelModal({ applicationId, onClose }: { applicationId: number; onClose: () => void }) {
  const cancel = useCancelApplication();
  return (
    <GlassModal
      title="지원을 취소할까요?"
      cancelLabel="닫기"
      closeDisabled={cancel.isPending}
      onClose={onClose}
      actions={
        <Button
          variant="danger"
          className="flex-1"
          disabled={cancel.isPending}
          onClick={() => cancel.mutate(applicationId, { onSettled: onClose })}
        >
          {cancel.isPending ? '처리 중...' : '지원 취소'}
        </Button>
      }
    />
  );
}

function ApplyAction({ job, me }: { job: JobDetail; me: Me | null }) {
  const navigate = useNavigate();
  const location = useLocation();
  const apply = useApply(job.id);
  const [confirmingId, setConfirmingId] = useState<number | null>(null);
  const button = decideApplyButton(job, me, todayKst());

  function action(): ReactNode {
    switch (button.kind) {
      case 'login':
        return (
          <Button
            size="lg"
            className="w-full"
            onClick={() => {
              void navigate(
                `/login?next=${encodeURIComponent(location.pathname + location.search)}`,
              );
            }}
          >
            지원하기
          </Button>
        );
      case 'apply':
        return (
          <Button
            size="lg"
            className="w-full"
            disabled={apply.isPending}
            onClick={() => apply.mutate()}
          >
            {apply.isPending ? '처리 중...' : '지원하기'}
          </Button>
        );
      case 'cancel': {
        const { applicationId } = button;
        return (
          <Button
            variant="secondary"
            size="lg"
            className="w-full"
            onClick={() => setConfirmingId(applicationId)}
          >
            지원 취소
          </Button>
        );
      }
      case 'disabled':
        return (
          <Button variant="secondary" size="lg" className="w-full" disabled>
            {button.label}
          </Button>
        );
      case 'none':
        return null;
    }
  }

  return (
    <>
      {action()}
      {confirmingId !== null && (
        <CancelModal applicationId={confirmingId} onClose={() => setConfirmingId(null)} />
      )}
    </>
  );
}

function OwnerGuide({ job }: { job: JobDetail }) {
  const reason =
    job.status === 'REJECTED'
      ? `반려 사유: ${job.rejectReason ?? '-'}`
      : job.status === 'CANCELED'
        ? `취소 사유: ${job.cancelReason ?? '-'}`
        : null;
  const editable = EDITABLE_STATUSES.includes(job.status);
  if (reason === null && !editable) {
    return null;
  }
  return (
    <section aria-label="작성자 안내" className={`${CARD} flex flex-col items-start gap-3`}>
      {reason !== null && (
        <p className="self-stretch rounded-xl bg-bg px-4 py-3 text-sm text-text">{reason}</p>
      )}
      {editable && (
        <Link to={`/jobs/${job.id}/edit`} className={LINK}>
          수정
        </Link>
      )}
    </section>
  );
}

function PosterRow({ job, showActions }: { job: JobDetail; showActions: boolean }) {
  const { poster } = job;
  return (
    <section aria-label="구인자" className={`${CARD} flex flex-wrap items-center gap-3 text-sm`}>
      <span className="text-text-sub">구인자</span>
      <span className="font-semibold text-text">{poster.name ?? '-'}</span>
      <Badge {...gradeBadge(poster.gradeCode)} />
      <span>평점 ★{formatRating(poster.avgRating)}</span>
      <span>완료 {poster.completedCount ?? 0}건</span>
      {showActions && (
        <div className="ml-auto flex items-center gap-2">
          <Link to={`/members/${poster.id}`} className={LINK}>
            프로필
          </Link>
          <Button variant="secondary">신고하기</Button>
        </div>
      )}
    </section>
  );
}

function JobDetailView({ job, me }: { job: JobDetail; me: Me | null }) {
  const viewer = viewerOf(job, me);
  const files = job.files ?? [];
  return (
    <>
      <Link to="/jobs" className={`self-start ${LINK}`}>
        목록으로
      </Link>
      <div className="flex items-start justify-between gap-4">
        <h1 className="text-2xl font-bold tracking-tight text-text">{job.title}</h1>
        <Badge {...JOB_STATUS[job.status]} />
      </div>
      {viewer === 'owner' && <OwnerGuide job={job} />}
      <div className="grid gap-4 sm:grid-cols-[1fr_20rem]">
        <section aria-label="공고 내용" className={`${CARD} flex flex-col gap-6`}>
          {files.length > 0 && (
            <ul className="flex flex-wrap gap-2">
              {files.map((file, index) => (
                <li key={file.id ?? index}>
                  <img
                    src={`/api/files/${file.id}`}
                    alt={file.originalName ?? '공고 사진'}
                    className="h-32 w-32 rounded-xl object-cover"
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
          <p className="text-sm text-text-sub">전체 작업일에 지원합니다.</p>
          <ApplyAction job={job} me={me} />
        </section>
      </div>
      <PosterRow job={job} showActions={viewer === 'user'} />
    </>
  );
}

function JobDetailContent({ id }: { id: number }) {
  const detail = useJobDetail(id);
  const auth = useAuth();
  if (detail.isPending || auth.status === 'loading') {
    return <SkeletonRows rows={5} />;
  }
  if (detail.isError) {
    return errorView(detail.error, 'query').display === 'notFound' ? (
      <JobNotFound />
    ) : (
      <AreaError error={detail.error} onRetry={() => void detail.refetch()} />
    );
  }
  switch (auth.status) {
    case 'error':
      return <AreaError error={auth.error} onRetry={auth.retry} />;
    case 'guest':
      return <JobDetailView job={detail.data} me={null} />;
    case 'member':
      return <JobDetailView job={detail.data} me={auth.me} />;
  }
}

export function JobDetailPage() {
  const { id } = useParams();
  return (
    <div className="flex flex-col gap-6 pb-10 pt-10">
      {id !== undefined && JOB_ID.test(id) ? <JobDetailContent id={Number(id)} /> : <JobNotFound />}
    </div>
  );
}
