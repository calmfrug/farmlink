import type { QueryKey } from '@tanstack/react-query';
import { useState } from 'react';
import { Callout } from '../../../seed-design/ui/callout';
import { Link, useParams } from 'react-router-dom';
import {
  useAdminJob,
  useHideJob,
  jobKey,
  useDeleteQuestionByAdmin,
} from '../../api/hooks/useAdminJobs';
import type { JobDetail } from '../../api/hooks/useJobs';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { ReasonModal } from '../../components/ReasonModal';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK, PAGE } from '../../components/styles';
import { StatusPage } from '../../components/StatusPage';
import { todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { CARD, JobHeading, JobInfo, PosterRow } from '../jobs/JobInfo';
import { DeleteQuestionAction, QuestionPage, useQuestionPage } from '../jobs/QuestionPanel';
import { canHideJob } from './jobActions';
import { isEntityId } from '../../lib/ids';

const LIST_PATH = '/admin/jobs';
export function HideModal({
  jobId,
  refreshKeys,
  onClose,
}: {
  jobId: number;
  refreshKeys?: readonly QueryKey[];
  onClose: () => void;
}) {
  const hide = useHideJob(jobId, refreshKeys);
  return (
    <ReasonModal
      title="공고를 내릴까요?"
      description="내리면 작성자 말고는 볼 수 없어요. 진행 중인 지원과 제안은 모두 취소돼요. 되돌릴 수 없어요."
      label="내린 사유"
      mode="required"
      confirmLabel="내리기"
      pending={hide.isPending}
      onConfirm={(reason, options) =>
        void hide.mutateAsync(reason).then(options.onSuccess, options.onError)
      }
      onClose={onClose}
    />
  );
}

function Decision({ job }: { job: JobDetail }) {
  const [open, setOpen] = useState(false);
  if (!canHideJob(job, todayKst())) {
    return null;
  }
  return (
    <section aria-label="처리" className={`${CARD} flex flex-col items-start gap-3`}>
      <Button variant="danger" onClick={() => setOpen(true)}>
        내리기
      </Button>
      {open && <HideModal jobId={job.id} onClose={() => setOpen(false)} />}
    </section>
  );
}

function Reasons({ job }: { job: JobDetail }) {
  const lines = [
    job.hiddenReason ? { tone: 'critical' as const, text: `내린 사유: ${job.hiddenReason}` } : null,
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
        <h2 className="text-lg font-bold tracking-tight text-text">문의</h2>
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
  return <StatusPage title="공고를 찾을 수 없어요." link={{ to: LIST_PATH, label: '목록으로' }} />;
}

export function AdminJobDetailPage() {
  const { id } = useParams();
  return (
    <div className={PAGE}>
      {id !== undefined && isEntityId(id) ? <JobDetailContent id={Number(id)} /> : <NotFoundJob />}
    </div>
  );
}
