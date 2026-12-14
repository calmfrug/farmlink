import { useState } from 'react';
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
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Forbidden } from '../../components/Forbidden';
import { Pagination } from '../../components/Pagination';
import { ReasonModal } from '../../components/ReasonModal';
import { ReportModal } from '../../components/ReportModal';
import { PageHeader } from '../../components/PageHeader';
import { TabsContent, TabsList, TabsRoot, TabsTrigger } from '../../../seed-design/ui/tabs';
import { RowMenu } from '../../components/RowMenu';
import { Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK, PAGE } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { formatDateTime, formatMonthDay, formatMonthDays, todayKst } from '../../lib/date';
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
  fields: {
    status: { kind: 'oneOf', values: Object.keys(APPLICATION_STATUS) },
    sort: { kind: 'oneOf', values: ['reliability'] },
  },
};

const COLUMNS = [
  '이름',
  '등급',
  '평점',
  '완료',
  '노쇼',
  '고른 날짜',
  '지원 상태',
  '지원 시각',
  '답변 기한',
  '연락처',
  '처리',
] as const;

function responseDeadlineText(item: ApplicantItem): string {
  if (item.status !== 'APPLIED' || item.responseDeadline == null) {
    return '-';
  }
  return item.responseDeadline === todayKst()
    ? '오늘까지'
    : `${formatMonthDay(item.responseDeadline)}까지`;
}

const CONTACT_NOTICE = '수락한 작업자의 연락처는 정산이 끝날 때까지 보여요.';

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
    <Modal
      title="지원을 수락할까요?"
      description={`${item.applicant.name}님을 수락해요. ${formatMonthDays(item.workDates)} 근무가 확정돼요.`}
      cancelLabel="닫기"
      closeDisabled={accept.isPending}
      onClose={onClose}
      actions={
        <Button
          pending={accept.isPending}
          className="flex-1"
          disabled={accept.isPending}
          onClick={() => accept.mutate(item.id, { onSettled: onClose })}
        >
          수락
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

function closedDatesOf(job: JobDetail): ReadonlySet<string> {
  return new Set(job.dateSlots.filter((slot) => slot.remaining === 0).map((slot) => slot.workDate));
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
  const closedDates = closedDatesOf(job);
  const hasClosedDate = item.workDates.some((date) => closedDates.has(date));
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
        {item.workDates
          .map((date) =>
            item.status === 'APPLIED' && closedDates.has(date)
              ? `${formatMonthDay(date)} (마감)`
              : formatMonthDay(date),
          )
          .join(', ')}
      </Td>
      <Td>
        <Badge {...APPLICATION_STATUS[item.status]} />
      </Td>
      <Td>{item.appliedAt === undefined ? '-' : formatDateTime(item.appliedAt)}</Td>
      <Td>{responseDeadlineText(item)}</Td>
      <Td>
        <Contact item={item} />
      </Td>
      <Td>
        <div className="flex flex-wrap items-center gap-2">
          {actions.accept !== 'hidden' && (
            <Button
              variant="secondary"
              size="sm"
              disabled={actions.accept === 'disabled' || hasClosedDate}
              onClick={() => onAction({ kind: 'accept', item })}
            >
              수락
            </Button>
          )}
          {actions.accept !== 'hidden' && hasClosedDate && (
            <span className="text-fg-neutral-muted">마감한 날짜가 있어요.</span>
          )}
          {actions.reject && (
            <Button variant="outline" size="sm" onClick={() => onAction({ kind: 'reject', item })}>
              거절
            </Button>
          )}
          {actions.cancel && (
            <Button variant="outline" size="sm" onClick={() => onAction({ kind: 'cancel', item })}>
              취소
            </Button>
          )}
          {actions.attendance && (
            <Link to={`/my/applications/${item.id}/attendance`} className={LINK}>
              출근 체크
            </Link>
          )}
          <Review item={item} />
          <RowMenu
            items={[{ label: '신고하기', onSelect: () => onAction({ kind: 'report', item }) }]}
          />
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
      <EmptyState message={filtered ? '조건에 맞는 지원자가 없어요.' : '아직 지원자가 없어요.'} />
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

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <>
      <section aria-label="공고 요약">
        <PageHeader title={job.title} badge={<Badge {...JOB_STATUS[job.status]} />} />
        <ul className="mt-2 flex flex-col gap-1 text-sm text-text-sub">
          {job.dateSlots.map((slot) => (
            <li key={slot.workDate}>
              {`${formatMonthDay(slot.workDate)} 수락 ${slot.acceptedCount} / 모집 ${headcount}명${slot.remaining === 0 ? ' (마감)' : ''}`}
            </li>
          ))}
        </ul>
      </section>
      <TabsRoot
        value={offersTab ? 'offers' : 'applicants'}
        onValueChange={(value) => setSearch(value === 'offers' ? { tab: 'offers' } : {})}
      >
        <TabsList aria-label="보기">
          <TabsTrigger value="applicants">지원자</TabsTrigger>
          <TabsTrigger value="offers">보낸 제안</TabsTrigger>
        </TabsList>
        <TabsContent value="offers" className="flex flex-col gap-6 pt-6">
          {offersTab && <SentOffersTab jobId={job.id} />}
        </TabsContent>
        <TabsContent value="applicants" className="flex flex-col gap-6 pt-6">
          {!offersTab && (
            <div className="flex flex-wrap items-start gap-4">
              <Select
                label="상태"
                name="status"
                size="medium"
                className="w-48"
                value={query.values.status ?? ''}
                onChange={(event) =>
                  setSearch(changeFilters(search, { status: event.target.value }))
                }
              >
                <option value="">전체</option>
                {Object.entries(APPLICATION_STATUS).map(([value, { label }]) => (
                  <option key={value} value={value}>
                    {label}
                  </option>
                ))}
              </Select>
              <div className="flex flex-col gap-2">
                <Select
                  label="정렬"
                  name="sort"
                  size="medium"
                  className="w-48"
                  value={query.values.sort ?? ''}
                  onChange={(event) =>
                    setSearch(changeFilters(search, { sort: event.target.value }))
                  }
                >
                  <option value="">지원순</option>
                  <option value="reliability">신뢰도순</option>
                </Select>
                {query.values.sort === 'reliability' && (
                  <p className="text-sm text-text-sub">
                    최근 90일 노쇼가 적은 순, 완료가 많은 순, 지원이 빠른 순으로 보여요.
                  </p>
                )}
              </div>
            </div>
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
        </TabsContent>
      </TabsRoot>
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
    <div className={PAGE}>
      {id !== undefined && isEntityId(id) ? <ApplicantsContent id={Number(id)} /> : <JobNotFound />}
    </div>
  );
}
