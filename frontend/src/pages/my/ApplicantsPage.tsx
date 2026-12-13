import { useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import {
  useAccept,
  useApplicants,
  useReject,
  type ApplicantItem,
  type ApplicantsParams,
} from '../../api/hooks/useApplicants';
import { useCancelApplication } from '../../api/hooks/useApplications';
import { useJobDetail, type JobDetail } from '../../api/hooks/useJobs';
import { useAuth } from '../../auth/useAuth';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button, buttonClass } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Forbidden } from '../../components/Forbidden';
import { Pagination } from '../../components/Pagination';
import { ReasonModal } from '../../components/ReasonModal';
import { ReportModal } from '../../components/ReportModal';
import { Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { formatDateTime, todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { formatRating } from '../../lib/format';
import { APPLICATION_STATUS, JOB_STATUS, gradeBadge } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { viewerOf } from '../jobs/applyButton';
import { JobNotFound } from '../jobs/JobNotFound';
import { applicantActions, contactOf } from './applicantActions';
import { SentOffersTab } from './SentOffersTab';
import { isEntityId } from '../../lib/ids';

const SCHEMA: ListSchema = {
  fields: { status: { kind: 'oneOf', values: Object.keys(APPLICATION_STATUS) } },
};

const COLUMNS = [
  '이름',
  '등급',
  '평점',
  '완료',
  '노쇼',
  '지원 상태',
  '지원 시각',
  '연락처',
  '처리',
] as const;

const CONTACT_NOTICE = '수락한 작업자의 연락처는 정산이 끝날 때까지 보입니다.';

type Pending = { kind: 'accept' | 'reject' | 'cancel' | 'report'; item: ApplicantItem } | null;

function AcceptModal({
  job,
  item,
  onClose,
}: {
  job: JobDetail;
  item: ApplicantItem;
  onClose: () => void;
}) {
  const accept = useAccept(job.id);
  return (
    <GlassModal
      title="지원을 수락할까요?"
      description={`${item.applicant.name}님을 수락합니다. ${(job.workDates ?? []).join(', ')} 근무가 확정됩니다.`}
      cancelLabel="닫기"
      closeDisabled={accept.isPending}
      onClose={onClose}
      actions={
        <Button
          className="flex-1"
          disabled={accept.isPending}
          onClick={() => accept.mutate(item.id, { onSettled: onClose })}
        >
          {accept.isPending ? '처리 중...' : '수락'}
        </Button>
      }
    />
  );
}

function RejectModal({
  jobId,
  item,
  onClose,
}: {
  jobId: number;
  item: ApplicantItem;
  onClose: () => void;
}) {
  const reject = useReject(jobId);
  return (
    <ReasonModal
      title="지원을 거절할까요?"
      label="거절 사유"
      mode="optional"
      confirmLabel="거절"
      pending={reject.isPending}
      onConfirm={(reason, options) => reject.mutate({ applicationId: item.id, reason }, options)}
      onClose={onClose}
    />
  );
}

function CancelModal({ item, onClose }: { item: ApplicantItem; onClose: () => void }) {
  const cancel = useCancelApplication('form');
  return (
    <ReasonModal
      title="수락을 취소할까요?"
      label="취소 사유"
      mode="optional"
      confirmLabel="수락 취소"
      pending={cancel.isPending}
      onConfirm={(reason, options) => cancel.mutate({ applicationId: item.id, reason }, options)}
      onClose={onClose}
    />
  );
}

function Contact({ item }: { item: ApplicantItem }) {
  const contact = contactOf(item.status, item.applicant.phone);
  switch (contact.kind) {
    case 'tel':
      return (
        <a href={`tel:${contact.phone}`} className={LINK}>
          {contact.phone}
        </a>
      );
    case 'text':
      return contact.text;
  }
}

function Review({ item }: { item: ApplicantItem }) {
  if (item.myReviewWritten === true) {
    return <span className="text-text-sub">평가 완료</span>;
  }
  if (item.reviewable === true) {
    return (
      <Link to={`/applications/${item.id}/review`} className={LINK}>
        평가
      </Link>
    );
  }
  return null;
}

function RowMenu({ onReport }: { onReport: () => void }) {
  const [anchor, setAnchor] = useState<{ top: number; bottom: number; right: number } | null>(null);
  const [above, setAbove] = useState(false);
  const trigger = useRef<HTMLButtonElement>(null);
  const menu = useRef<HTMLDivElement>(null);
  const menuId = useId();
  const open = anchor !== null;

  useLayoutEffect(() => {
    if (anchor !== null && menu.current !== null) {
      const height = menu.current.getBoundingClientRect().height;
      setAbove(window.innerHeight - anchor.bottom < height + 8);
    }
  }, [anchor]);

  useEffect(() => {
    if (!open) {
      return;
    }
    menu.current?.querySelector<HTMLElement>('[role="menuitem"]')?.focus();
    function close() {
      setAnchor(null);
    }
    function closeOnOutsidePointer(event: PointerEvent) {
      const target = event.target;
      if (
        target instanceof Node &&
        !trigger.current?.contains(target) &&
        !menu.current?.contains(target)
      ) {
        close();
      }
    }
    function closeOnEscape(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        close();
        trigger.current?.focus();
      }
    }
    document.addEventListener('pointerdown', closeOnOutsidePointer);
    document.addEventListener('keydown', closeOnEscape);
    window.addEventListener('scroll', close, true);
    window.addEventListener('resize', close);
    return () => {
      document.removeEventListener('pointerdown', closeOnOutsidePointer);
      document.removeEventListener('keydown', closeOnEscape);
      window.removeEventListener('scroll', close, true);
      window.removeEventListener('resize', close);
    };
  }, [open]);

  function toggle() {
    if (open || trigger.current === null) {
      setAnchor(null);
      return;
    }
    const rect = trigger.current.getBoundingClientRect();
    setAbove(false);
    setAnchor({ top: rect.top, bottom: rect.bottom, right: window.innerWidth - rect.right });
  }

  return (
    <>
      <button
        ref={trigger}
        type="button"
        className={buttonClass('secondary')}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={menuId}
        onClick={toggle}
      >
        더보기
      </button>
      {anchor !== null &&
        createPortal(
          <div
            ref={menu}
            id={menuId}
            role="menu"
            style={
              above
                ? { bottom: window.innerHeight - anchor.top + 8, right: anchor.right }
                : { top: anchor.bottom + 8, right: anchor.right }
            }
            className="fixed z-10 min-w-36 rounded-xl bg-surface p-1 shadow-[0_8px_32px_rgb(0_0_0/0.08)]"
          >
            <button
              type="button"
              role="menuitem"
              className="block w-full rounded-xl px-3 py-2 text-left text-sm hover:bg-tint focus-visible:bg-tint"
              onClick={() => {
                setAnchor(null);
                onReport();
              }}
            >
              신고하기
            </button>
          </div>,
          document.body,
        )}
    </>
  );
}

function ApplicantRow({
  job,
  item,
  onAction,
}: {
  job: JobDetail;
  item: ApplicantItem;
  onAction: (pending: Pending) => void;
}) {
  const actions = applicantActions(item.status, job, todayKst());
  const { applicant } = item;
  return (
    <tr>
      <Td>
        <Link to={`/members/${applicant.id}`} className={LINK}>
          {applicant.name}
        </Link>
      </Td>
      <Td>
        <Badge {...gradeBadge(applicant.gradeCode)} />
      </Td>
      <Td>{formatRating(applicant.avgRating)}</Td>
      <Td>{applicant.completedCount ?? 0}</Td>
      <Td>{applicant.noShowCount90d ?? 0}</Td>
      <Td>
        <Badge {...APPLICATION_STATUS[item.status]} />
      </Td>
      <Td>{item.appliedAt === undefined ? '-' : formatDateTime(item.appliedAt)}</Td>
      <Td>
        <Contact item={item} />
      </Td>
      <Td>
        <div className="flex flex-wrap items-center gap-2">
          {actions.accept !== 'hidden' && (
            <Button
              disabled={actions.accept === 'disabled'}
              onClick={() => onAction({ kind: 'accept', item })}
            >
              수락
            </Button>
          )}
          {actions.reject && (
            <Button variant="secondary" onClick={() => onAction({ kind: 'reject', item })}>
              거절
            </Button>
          )}
          {actions.cancel && (
            <Button variant="secondary" onClick={() => onAction({ kind: 'cancel', item })}>
              취소
            </Button>
          )}
          {actions.attendance && (
            <Link to={`/my/applications/${item.id}/attendance`} className={LINK}>
              출근 체크
            </Link>
          )}
          <Review item={item} />
          <RowMenu onReport={() => onAction({ kind: 'report', item })} />
        </div>
      </Td>
    </tr>
  );
}

function ApplicantList({
  job,
  params,
  filtered,
  page,
  onPage,
}: {
  job: JobDetail;
  params: ApplicantsParams;
  filtered: boolean;
  page: number;
  onPage: (page: number) => void;
}) {
  const applicants = useApplicants(job.id, params);
  const [pending, setPending] = useState<Pending>(null);
  if (applicants.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (applicants.isError) {
    return <AreaError error={applicants.error} onRetry={() => void applicants.refetch()} />;
  }
  if (applicants.data.totalElements === 0) {
    return (
      <EmptyState
        message={filtered ? '조건에 맞는 지원자가 없습니다.' : '아직 지원자가 없습니다.'}
      />
    );
  }
  const close = () => setPending(null);
  return (
    <div className="flex flex-col gap-4">
      <Table columns={COLUMNS}>
        {applicants.data.content.map((item) => (
          <ApplicantRow key={item.id} job={job} item={item} onAction={setPending} />
        ))}
      </Table>
      <p className="text-sm text-text-sub">{CONTACT_NOTICE}</p>
      <div className="flex justify-center">
        <Pagination page={page} totalPages={applicants.data.totalPages} onChange={onPage} />
      </div>
      {pending?.kind === 'accept' && <AcceptModal job={job} item={pending.item} onClose={close} />}
      {pending?.kind === 'reject' && (
        <RejectModal jobId={job.id} item={pending.item} onClose={close} />
      )}
      {pending?.kind === 'cancel' && <CancelModal item={pending.item} onClose={close} />}
      {pending?.kind === 'report' && (
        <ReportModal
          targetId={pending.item.applicant.id}
          applicationId={pending.item.id}
          jobPostId={job.id}
          onClose={close}
        />
      )}
    </div>
  );
}

function Applicants({ job }: { job: JobDetail }) {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const offersTab = search.get('tab') === 'offers';
  const headcount = job.headcount ?? 0;
  const accepted = headcount - (job.remainingHeadcount ?? 0);

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <>
      <section aria-label="공고 요약" className="flex flex-wrap items-center gap-4">
        <h1 className="text-2xl font-bold tracking-tight text-text">{job.title}</h1>
        <span className="text-base text-text tabular-nums">
          {`수락 ${accepted} / 모집 ${headcount}명`}
        </span>
        <Badge {...JOB_STATUS[job.status]} />
      </section>
      <div role="group" aria-label="보기" className="flex gap-2">
        <Button
          variant={offersTab ? 'secondary' : 'primary'}
          aria-pressed={!offersTab}
          onClick={() => setSearch({})}
        >
          지원자
        </Button>
        <Button
          variant={offersTab ? 'primary' : 'secondary'}
          aria-pressed={offersTab}
          onClick={() => setSearch({ tab: 'offers' })}
        >
          보낸 제안
        </Button>
      </div>
      {offersTab && <SentOffersTab jobId={job.id} />}
      {!offersTab && (
        <Select
          label="상태"
          name="status"
          className="w-48"
          value={query.values.status ?? ''}
          onChange={(event) => setSearch(changeFilters(search, { status: event.target.value }))}
        >
          <option value="">전체</option>
          {Object.entries(APPLICATION_STATUS).map(([value, { label }]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </Select>
      )}
      {!offersTab && request.kind === 'ready' && (
        <ApplicantList
          job={job}
          params={Object.fromEntries(request.params)}
          filtered={query.values.status !== undefined}
          page={query.page}
          onPage={changePage}
        />
      )}
    </>
  );
}

function ApplicantsContent({ id }: { id: number }) {
  const detail = useJobDetail(id);
  const auth = useAuth();
  if (detail.isPending || auth.status !== 'member') {
    return <SkeletonRows rows={5} />;
  }
  if (detail.isError && errorView(detail.error, 'query').display === 'notFound') {
    return <JobNotFound />;
  }
  if (detail.isError && detail.data === undefined) {
    return <AreaError error={detail.error} onRetry={() => void detail.refetch()} />;
  }
  if (viewerOf(detail.data, auth.me) !== 'owner') {
    return <Forbidden home="user" />;
  }
  return <Applicants job={detail.data} />;
}

export function ApplicantsPage() {
  const { id } = useParams();
  return (
    <div className="flex flex-col gap-6 pb-10 pt-10">
      {id !== undefined && isEntityId(id) ? <ApplicantsContent id={Number(id)} /> : <JobNotFound />}
    </div>
  );
}
