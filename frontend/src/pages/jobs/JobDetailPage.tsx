import { useState, type ReactNode } from 'react';
import { Callout } from '../../../seed-design/ui/callout';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { useApply, useCancelApplication } from '../../api/hooks/useApplications';
import { useJobDetail, type JobDetail } from '../../api/hooks/useJobs';
import type { Me } from '../../auth/AuthContext';
import { useAuth } from '../../auth/useAuth';
import { AreaError } from '../../components/AreaError';
import { Button, LinkButton } from '../../components/Button';
import { DateSlotPicker } from '../../components/DateSlotPicker';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK, PAGE } from '../../components/styles';
import { Modal } from '../../components/Modal';
import { todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { decideApplyButton, viewerOf } from './applyButton';
import { JobNotFound } from './JobNotFound';
import { CARD, JobHeading, JobInfo, PosterRow } from './JobInfo';
import { JobQuestions } from './JobQuestions';
import { isEntityId } from '../../lib/ids';

const EDITABLE_STATUSES: readonly JobDetail['status'][] = ['OPEN'];

function CancelModal({ applicationId, onClose }: { applicationId: number; onClose: () => void }) {
  const cancel = useCancelApplication();
  return (
    <Modal
      title="지원을 취소할까요?"
      description="취소한 지원은 되돌릴 수 없어요."
      cancelLabel="닫기"
      closeDisabled={cancel.isPending}
      onClose={onClose}
      actions={
        <Button
          pending={cancel.isPending}
          variant="danger"
          className="flex-1"
          disabled={cancel.isPending}
          onClick={() => cancel.mutate({ applicationId }, { onSettled: onClose })}
        >
          지원 취소
        </Button>
      }
    />
  );
}

function workDatesMessage(error: unknown): string | undefined {
  if (error === null) {
    return undefined;
  }
  const view = errorView(error, 'form');
  if (view.display !== 'field' && view.display !== 'form') {
    return undefined;
  }
  return (
    view.fieldErrors.find((fieldError) => fieldError.field === 'workDates')?.message ?? view.message
  );
}

function ApplySection({ job, me }: { job: JobDetail; me: Me | null }) {
  const navigate = useNavigate();
  const location = useLocation();
  const apply = useApply(job.id);
  const [confirmingId, setConfirmingId] = useState<number | null>(null);
  const allDates = job.dateSlots.map((slot) => slot.workDate);
  const [picked, setPicked] = useState<string[]>(allDates);
  const button = decideApplyButton(job, me, todayKst());
  const selected = picked.filter((date) => allDates.includes(date));
  const closedPicked = job.dateSlots.some(
    (slot) => slot.remaining === 0 && selected.includes(slot.workDate),
  );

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
            pending={apply.isPending}
            size="lg"
            className="w-full"
            disabled={apply.isPending || selected.length === 0}
            onClick={() => apply.mutate(selected)}
          >
            지원하기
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
      <DateSlotPicker
        label="지원할 날짜"
        dateSlots={job.dateSlots}
        headcount={job.headcount ?? 0}
        selection={button.kind === 'apply' ? { selected, onChange: setPicked } : undefined}
        error={button.kind === 'apply' ? workDatesMessage(apply.error) : undefined}
      />
      {button.kind === 'apply' && (
        <p className="text-sm text-fg-neutral-subtle">일할 수 있는 날짜를 골라 지원해요.</p>
      )}
      {button.kind === 'apply' && closedPicked && (
        <p className="text-sm text-fg-neutral-subtle">
          마감한 날짜는 자리가 나면 자동으로 수락돼요.
        </p>
      )}
      {action()}
      {confirmingId !== null && (
        <CancelModal applicationId={confirmingId} onClose={() => setConfirmingId(null)} />
      )}
    </>
  );
}

type OwnerNotice = { tone: 'critical' | 'neutral'; title?: string; text: string };

function ownerNotices(job: JobDetail): OwnerNotice[] {
  if (job.status === 'HIDDEN') {
    return [
      {
        tone: 'critical',
        title: '관리자가 내린 공고예요.',
        text: `내린 사유: ${job.hiddenReason ?? '-'}`,
      },
    ];
  }
  if (job.status === 'CANCELED') {
    return [{ tone: 'neutral', text: `취소 사유: ${job.cancelReason ?? '-'}` }];
  }
  return [];
}

function OwnerGuide({ job }: { job: JobDetail }) {
  const notices = ownerNotices(job);
  if (notices.length === 0) {
    return null;
  }
  return (
    <section aria-label="작성자 안내" className={`${CARD} flex flex-col items-start gap-3`}>
      {notices.map((notice) => (
        <Callout
          key={notice.text}
          tone={notice.tone}
          title={notice.title}
          description={notice.text}
          className="self-stretch"
        />
      ))}
    </section>
  );
}

function JobDetailView({ job, me }: { job: JobDetail; me: Me | null }) {
  const viewer = viewerOf(job, me);
  return (
    <>
      <Link to="/jobs" className={`self-start text-sm ${LINK}`}>
        목록으로
      </Link>
      <JobHeading
        job={job}
        action={
          viewer === 'owner' && EDITABLE_STATUSES.includes(job.status) ? (
            <LinkButton to={`/jobs/${job.id}/edit`} variant="outline" size="sm">
              수정
            </LinkButton>
          ) : undefined
        }
      />
      {viewer === 'owner' && <OwnerGuide job={job} />}
      <JobInfo job={job}>
        <ApplySection key={job.id} job={job} me={me} />
      </JobInfo>
      <PosterRow job={job} showActions={viewer === 'user'} />
      <JobQuestions job={job} me={me} />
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
    <div className={PAGE}>
      {id !== undefined && isEntityId(id) ? <JobDetailContent id={Number(id)} /> : <JobNotFound />}
    </div>
  );
}
