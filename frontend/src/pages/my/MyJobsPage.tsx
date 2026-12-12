import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  useCancelJob,
  useDeleteJob,
  useMyJobs,
  type MyJob,
  type MyJobsParams,
} from '../../api/hooks/useMyJobs';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { ReasonModal } from '../../components/ReasonModal';
import { Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { formatDate, todayKst } from '../../lib/date';
import { formatWon } from '../../lib/format';
import { JOB_STATUS } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { myJobActions } from './myJobActions';

const SCHEMA: ListSchema = {
  fields: { status: { kind: 'oneOf', values: Object.keys(JOB_STATUS) } },
};

const COLUMNS = ['제목', '상태', '작업 기간', '남은 인원', '일당', '등록일', '관리'] as const;

type Pending = { kind: 'delete' | 'cancel'; jobId: number } | null;

function DeleteModal({ jobId, onClose }: { jobId: number; onClose: () => void }) {
  const remove = useDeleteJob();
  return (
    <GlassModal
      title="공고를 삭제할까요?"
      cancelLabel="닫기"
      closeDisabled={remove.isPending}
      onClose={onClose}
      actions={
        <Button
          variant="danger"
          className="flex-1"
          disabled={remove.isPending}
          onClick={() => remove.mutate(jobId, { onSettled: onClose })}
        >
          {remove.isPending ? '처리 중...' : '삭제'}
        </Button>
      }
    />
  );
}

function CancelModal({ jobId, onClose }: { jobId: number; onClose: () => void }) {
  const cancel = useCancelJob();
  return (
    <ReasonModal
      title="공고를 취소할까요?"
      description="공고를 취소하면 지원 건과 남은 근무가 함께 취소됩니다."
      label="취소 사유"
      mode="required"
      confirmLabel="공고 취소"
      pending={cancel.isPending}
      onConfirm={(reason) => cancel.mutate({ jobId, reason }, { onSettled: onClose })}
      onClose={onClose}
    />
  );
}

function MyJobRow({ job, onAction }: { job: MyJob; onAction: (pending: Pending) => void }) {
  const actions = myJobActions(job, todayKst());
  return (
    <tr>
      <Td>
        <Link to={`/jobs/${job.id}`} className={LINK}>
          {job.title}
        </Link>
      </Td>
      <Td>
        <Badge {...JOB_STATUS[job.status]} />
      </Td>
      <Td>{`${job.firstWorkDate} ~ ${job.lastWorkDate}`}</Td>
      <Td>{`${job.remainingHeadcount ?? 0} / ${job.headcount ?? 0}명`}</Td>
      <Td>{formatWon(job.dailyWage ?? 0)}</Td>
      <Td>{job.createdAt === undefined ? '-' : formatDate(job.createdAt)}</Td>
      <Td>
        <div className="flex flex-wrap items-center gap-2">
          {actions.applicants && (
            <Link to={`/my/jobs/${job.id}/applicants`} className={LINK}>
              지원자 관리
            </Link>
          )}
          {actions.edit && (
            <Link to={`/jobs/${job.id}/edit`} className={LINK}>
              수정
            </Link>
          )}
          {actions.delete && (
            <Button variant="secondary" onClick={() => onAction({ kind: 'delete', jobId: job.id })}>
              삭제
            </Button>
          )}
          {actions.cancel && (
            <Button variant="secondary" onClick={() => onAction({ kind: 'cancel', jobId: job.id })}>
              취소
            </Button>
          )}
        </div>
      </Td>
    </tr>
  );
}

function MyJobList({
  params,
  filtered,
  page,
  onPage,
}: {
  params: MyJobsParams;
  filtered: boolean;
  page: number;
  onPage: (page: number) => void;
}) {
  const jobs = useMyJobs(params);
  const [pending, setPending] = useState<Pending>(null);
  if (jobs.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (jobs.isError) {
    return <AreaError error={jobs.error} onRetry={() => void jobs.refetch()} />;
  }
  if (jobs.data.totalElements === 0 && filtered) {
    return <EmptyState message="조건에 맞는 공고가 없습니다." />;
  }
  if (jobs.data.totalElements === 0) {
    return (
      <EmptyState
        message="등록한 공고가 없습니다. 공고를 등록해 보세요."
        link={{ to: '/jobs/new', label: '공고 등록하기' }}
      />
    );
  }
  const close = () => setPending(null);
  return (
    <div className="flex flex-col gap-4">
      <Table columns={COLUMNS}>
        {jobs.data.content.map((job) => (
          <MyJobRow key={job.id} job={job} onAction={setPending} />
        ))}
      </Table>
      <div className="flex justify-center">
        <Pagination page={page} totalPages={jobs.data.totalPages} onChange={onPage} />
      </div>
      {pending?.kind === 'delete' && <DeleteModal jobId={pending.jobId} onClose={close} />}
      {pending?.kind === 'cancel' && <CancelModal jobId={pending.jobId} onClose={close} />}
    </div>
  );
}

export function MyJobsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <div className="flex flex-col gap-6 pb-10 pt-10">
      <h1 className="text-2xl font-bold tracking-tight text-text">내 공고</h1>
      <Select
        label="상태"
        name="status"
        className="w-48"
        value={query.values.status ?? ''}
        onChange={(event) => setSearch(changeFilters(search, { status: event.target.value }))}
      >
        <option value="">전체</option>
        {Object.entries(JOB_STATUS).map(([value, { label }]) => (
          <option key={value} value={value}>
            {label}
          </option>
        ))}
      </Select>
      {request.kind === 'ready' && (
        <MyJobList
          params={Object.fromEntries(request.params)}
          filtered={query.values.status !== undefined}
          page={query.page}
          onPage={changePage}
        />
      )}
    </div>
  );
}
