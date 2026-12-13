import { useState } from 'react';
import { Callout } from '../../../seed-design/ui/callout';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  useAdminJob,
  useApproveJob,
  jobKey,
  useDeleteQuestionByAdmin,
  useRejectJob,
} from '../../api/hooks/useAdminJobs';
import type { JobDetail } from '../../api/hooks/useJobs';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { ReasonModal } from '../../components/ReasonModal';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK } from '../../components/styles';
import { StatusPage } from '../../components/StatusPage';
import { Modal } from '../../components/Modal';
import { todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { CARD, JobHeading, JobInfo, PosterRow } from '../jobs/JobInfo';
import { DeleteQuestionAction, QuestionPage, useQuestionPage } from '../jobs/QuestionPanel';
import { jobActions } from './jobActions';
import { isEntityId } from '../../lib/ids';

const LIST_PATH = '/admin/jobs';
const LATE_APPROVAL = '첫 작업일이 지나 승인할 수 없습니다. 반려하세요.';

function ApproveModal({ jobId, onClose }: { jobId: number; onClose: () => void }) {
  const navigate = useNavigate();
  const approve = useApproveJob(jobId);
  return (
    <Modal
      title="공고를 승인할까요?"
      cancelLabel="닫기"
      closeDisabled={approve.isPending}
      onClose={onClose}
      actions={
        <Button
          pending={approve.isPending}
          className="flex-1"
          disabled={approve.isPending}
          onClick={() =>
            void approve
              .mutateAsync()
              .then(() => navigate(LIST_PATH))
              .catch(() => undefined)
              .finally(onClose)
          }
        >
          승인
        </Button>
      }
    />
  );
}

function RejectModal({ jobId, onClose }: { jobId: number; onClose: () => void }) {
  const navigate = useNavigate();
  const reject = useRejectJob(jobId);
  return (
    <ReasonModal
      title="공고를 반려할까요?"
      label="반려 사유"
      mode="required"
      confirmLabel="반려"
      pending={reject.isPending}
      onConfirm={(reason, options) =>
        void reject.mutateAsync(reason).then(() => {
          options.onSuccess();
          return navigate(LIST_PATH);
        }, options.onError)
      }
      onClose={onClose}
    />
  );
}

function Decision({ job }: { job: JobDetail }) {
  const [dialog, setDialog] = useState<'approve' | 'reject' | null>(null);
  const actions = jobActions(job, todayKst());
  if (actions.approve === 'hidden' && !actions.reject) {
    return null;
  }
  return (
    <section aria-label="처리" className={`${CARD} flex flex-col items-start gap-3`}>
      <div className="flex gap-2">
        <Button disabled={actions.approve === 'disabled'} onClick={() => setDialog('approve')}>
          승인
        </Button>
        <Button variant="danger" onClick={() => setDialog('reject')}>
          반려
        </Button>
      </div>
      {actions.approve === 'disabled' && <p className="text-sm text-danger">{LATE_APPROVAL}</p>}
      {dialog === 'approve' && <ApproveModal jobId={job.id} onClose={() => setDialog(null)} />}
      {dialog === 'reject' && <RejectModal jobId={job.id} onClose={() => setDialog(null)} />}
    </section>
  );
}

function Reasons({ job }: { job: JobDetail }) {
  const lines = [
    job.rejectReason ? { tone: 'critical' as const, text: `반려 사유: ${job.rejectReason}` } : null,
    job.cancelReason ? { tone: 'neutral' as const, text: `취소 사유: ${job.cancelReason}` } : null,
  ].filter((line) => line !== null);
  if (lines.length === 0) {
    return null;
  }
  return (
    <section aria-label="처리 사유" className={`${CARD} flex flex-col gap-2`}>
      {lines.map((line) => (
        <Callout key={line.text} tone={line.tone} description={line.text} />
      ))}
    </section>
  );
}

function QuestionActions({ jobId, questionId }: { jobId: number; questionId: number }) {
  const remove = useDeleteQuestionByAdmin(jobId);
  return (
    <div className="flex gap-2">
      <DeleteQuestionAction questionId={questionId} remove={remove} />
    </div>
  );
}

function Questions({ jobId }: { jobId: number }) {
  const [page, changePage] = useQuestionPage();
  return (
    <QuestionPage
      jobId={jobId}
      jobKeyOf={jobKey}
      page={page}
      onPage={changePage}
      renderActions={(item) => <QuestionActions jobId={jobId} questionId={item.id} />}
    />
  );
}

function JobDetailView({ job }: { job: JobDetail }) {
  return (
    <>
      <Link to={LIST_PATH} className={`self-start ${LINK}`}>
        목록으로
      </Link>
      <JobHeading job={job} />
      <Reasons job={job} />
      <Decision job={job} />
      <JobInfo job={job} />
      <PosterRow job={job} showActions={false} />
      <section aria-label="문의" className={`${CARD} flex flex-col gap-4`}>
        <h2 className="text-lg font-bold text-text">문의</h2>
        <Questions jobId={job.id} />
      </section>
    </>
  );
}

function JobDetailContent({ id }: { id: number }) {
  const detail = useAdminJob(id);
  if (detail.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (detail.isError) {
    return errorView(detail.error, 'query').display === 'notFound' ? (
      <NotFoundJob />
    ) : (
      <AreaError error={detail.error} onRetry={() => void detail.refetch()} />
    );
  }
  return <JobDetailView job={detail.data} />;
}

function NotFoundJob() {
  return (
    <StatusPage title="공고를 찾을 수 없습니다." link={{ to: LIST_PATH, label: '목록으로' }} />
  );
}

export function AdminJobDetailPage() {
  const { id } = useParams();
  return (
    <div className="flex flex-col gap-6 pb-10 pt-10">
      {id !== undefined && isEntityId(id) ? <JobDetailContent id={Number(id)} /> : <NotFoundJob />}
    </div>
  );
}
