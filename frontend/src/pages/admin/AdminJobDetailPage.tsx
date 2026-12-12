import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import {
  useAdminJob,
  useApproveJob,
  jobKey,
  useDeleteQuestionByAdmin,
  useRejectJob,
} from '../../api/hooks/useAdminJobs';
import { useJobQuestions } from '../../api/hooks/useJobQuestions';
import type { JobDetail } from '../../api/hooks/useJobs';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { Pagination } from '../../components/Pagination';
import { ReasonModal } from '../../components/ReasonModal';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK } from '../../components/styles';
import { StatusPage } from '../../components/StatusPage';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { CARD, JobHeading, JobInfo, PosterRow } from '../jobs/JobInfo';
import { JOB_ID } from '../jobs/JobNotFound';
import { JobQuestionList } from '../jobs/JobQuestionList';
import { jobActions } from './jobActions';

const LIST_PATH = '/admin/jobs';
const PAGE_KEY = 'qpage';
const PAGE = /^[1-9]\d*$/;
const LATE_APPROVAL = '첫 작업일이 지나 승인할 수 없습니다. 반려하세요.';

function ApproveModal({ jobId, onClose }: { jobId: number; onClose: () => void }) {
  const navigate = useNavigate();
  const approve = useApproveJob(jobId);
  return (
    <GlassModal
      title="공고를 승인할까요?"
      cancelLabel="닫기"
      closeDisabled={approve.isPending}
      onClose={onClose}
      actions={
        <Button
          className="flex-1"
          disabled={approve.isPending}
          onClick={() =>
            approve.mutate(undefined, {
              onSuccess: () => void navigate(LIST_PATH),
              onSettled: onClose,
            })
          }
        >
          {approve.isPending ? '처리 중...' : '승인'}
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
        reject.mutate(reason, {
          onSuccess: () => {
            options.onSuccess();
            void navigate(LIST_PATH);
          },
          onError: options.onError,
        })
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
    job.rejectReason ? `반려 사유: ${job.rejectReason}` : null,
    job.cancelReason ? `취소 사유: ${job.cancelReason}` : null,
  ].filter((line) => line !== null);
  if (lines.length === 0) {
    return null;
  }
  return (
    <section aria-label="처리 사유" className={`${CARD} flex flex-col gap-2`}>
      {lines.map((line) => (
        <p key={line} className="rounded-xl bg-bg px-4 py-3 text-sm text-text">
          {line}
        </p>
      ))}
    </section>
  );
}

function DeleteModal({
  jobId,
  questionId,
  onClose,
}: {
  jobId: number;
  questionId: number;
  onClose: () => void;
}) {
  const remove = useDeleteQuestionByAdmin(jobId);
  return (
    <GlassModal
      title="문의를 삭제할까요?"
      cancelLabel="닫기"
      closeDisabled={remove.isPending}
      onClose={onClose}
      actions={
        <Button
          variant="danger"
          className="flex-1"
          disabled={remove.isPending}
          onClick={() => remove.mutate(questionId, { onSettled: onClose })}
        >
          {remove.isPending ? '처리 중...' : '삭제'}
        </Button>
      }
    />
  );
}

function DeleteAction({ jobId, questionId }: { jobId: number; questionId: number }) {
  const [deleting, setDeleting] = useState(false);
  return (
    <div className="flex gap-2">
      <Button variant="secondary" onClick={() => setDeleting(true)}>
        삭제
      </Button>
      {deleting && (
        <DeleteModal jobId={jobId} questionId={questionId} onClose={() => setDeleting(false)} />
      )}
    </div>
  );
}

function Questions({ jobId }: { jobId: number }) {
  const [search, setSearch] = useSearchParams();
  const value = search.get(PAGE_KEY) ?? '';
  const page = PAGE.test(value) ? Number(value) : 1;
  const client = useQueryClient();
  const questions = useJobQuestions(jobId, { page: String(page - 1) });
  const notFound = questions.isError && errorView(questions.error, 'query').display === 'notFound';

  useEffect(() => {
    if (notFound) {
      void client.invalidateQueries({ queryKey: jobKey(jobId) });
    }
  }, [notFound, client, jobId]);

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set(PAGE_KEY, String(next));
      return params;
    });
  }

  if (questions.isPending) {
    return <SkeletonRows rows={3} />;
  }
  if (questions.isError) {
    return <AreaError error={questions.error} onRetry={() => void questions.refetch()} />;
  }
  const pastLastPage = questions.data.content.length === 0 && questions.data.totalElements > 0;
  return (
    <>
      {!pastLastPage && (
        <JobQuestionList
          items={questions.data.content}
          renderActions={(item) => <DeleteAction jobId={jobId} questionId={item.id} />}
        />
      )}
      <div className="flex justify-center">
        <Pagination page={page} totalPages={questions.data.totalPages} onChange={changePage} />
      </div>
    </>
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
      {id !== undefined && JOB_ID.test(id) ? <JobDetailContent id={Number(id)} /> : <NotFoundJob />}
    </div>
  );
}
