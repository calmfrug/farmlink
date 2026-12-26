import { HStack, VStack } from '@astryxdesign/core/Layout';
import { ArrowUpDown } from 'lucide-react';
import { useCallback, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import {
  useAccept,
  useApplicants,
  useReject,
  type ApplicantItem,
} from '../../api/hooks/useApplicants';
import type { QueryValues } from '../../api/paths';
import { useCancelApplication } from '../../api/hooks/useApplications';
import { useJobDetail, type JobDetail } from '../../api/hooks/useJobs';
import { useAuth } from '../../auth/useAuth';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { ButtonLink } from '../../components/ButtonLink';
import { Card } from '../../components/Card';
import { Chips } from '../../components/Chips';
import { EmptyState } from '../../components/EmptyState';
import { Forbidden } from '../../components/Forbidden';
import { ImpactTarget } from '../../components/ImpactTarget';
import { MenuSelect } from '../../components/MenuSelect';
import { NoteLine, Row, RowList } from '../../components/RowList';
import { PhoneLink } from '../../components/PhoneLink';
import { StatusTag } from '../../components/StatusTag';
import { SlotButtons } from '../../components/WorkDateSlots';
import { Pagination } from '../../components/Pagination';
import { ReasonModal } from '../../components/ReasonModal';
import { ReportModal } from '../../components/ReportModal';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { RowMenu } from '../../components/RowMenu';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Modal } from '../../components/Modal';
import {
  formatMonthDay,
  formatMonthDays,
  formatRecentTime,
  formatShortDay,
  todayKst,
} from '../../lib/date';
import { useHitstop } from '../../lib/impact';
import { APPLICATION_STATUS, JOB_STATUS } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { viewerOf } from '../jobs/applyButton';
import { JobNotFound } from '../jobs/JobNotFound';
import { applicantActions, contactOf } from './applicantActions';
import { PersonName, personNotesOf } from './personRow';
import { SentOffersTab } from './SentOffersTab';
import { payText, workTimeOf } from '../../lib/workTime';
import { isEntityId } from '../../lib/ids';
import { usePageChange } from '../../lib/usePageChange';

const SCHEMA: ListSchema<'/api/jobs/{id}/applications'> = {
  fields: {
    status: { kind: 'oneOf', values: Object.keys(APPLICATION_STATUS) },
    sort: { kind: 'oneOf', values: ['reliability'] },
    workDate: { kind: 'date' },
  },
};

const STATUS_OPTIONS = [
  { value: '', label: '전체' },
  ...Object.entries(APPLICATION_STATUS).map(([value, { label }]) => ({ value, label })),
];

const SORT_OPTIONS = [
  { value: '', label: '지원순' },
  { value: 'reliability', label: '신뢰도순' },
];

const TABS = [
  { value: 'applicants', label: '지원자' },
  { value: 'offers', label: '보낸 제안' },
] as const;

function deadlineNotesOf({ status, responseDeadline }: ApplicantItem): string[] {
  if (status !== 'APPLIED' || responseDeadline == null) {
    return [];
  }
  const day = responseDeadline === todayKst() ? '오늘' : formatShortDay(responseDeadline);
  return [`${day}까지 답해 주세요`];
}

const CONTACT_NOTICE = '수락한 작업자의 연락처는 정산이 끝날 때까지 보여요.';

type Pending = { kind: 'accept' | 'reject' | 'cancel' | 'report'; item: ApplicantItem } | null;

function AcceptModal({
  job,
  item,
  onAccepted,
  onClose,
}: {
  job: JobDetail;
  item: ApplicantItem;
  onAccepted: (id: number) => void;
  onClose: () => void;
}) {
  const hold = useHitstop();
  const accept = useAccept(job.id, hold);
  return (
    <Modal
      title="지원을 수락할까요?"
      description={`${item.applicant.name}님을 수락해요. ${formatMonthDays(item.workDates)} 근무가 확정돼요. 근로계약서는 일을 시작하기 전에 두 분이 직접 작성해 주세요.`}
      cancelLabel="닫기"
      closeDisabled={accept.isPending}
      onClose={onClose}
      action={{
        label: '수락',
        pending: accept.isPending,
        onAction: () =>
          accept.mutate(item.id, { onSuccess: () => onAccepted(item.id), onSettled: onClose }),
      }}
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

function hasClosedDate(item: ApplicantItem, closedDates: ReadonlySet<string>): boolean {
  return item.workDates.some((date) => closedDates.has(date));
}

function workDatesText(item: ApplicantItem, closedDates: ReadonlySet<string>): string {
  return item.workDates
    .map((date) =>
      item.status === 'APPLIED' && closedDates.has(date)
        ? `${formatMonthDay(date)} (마감)`
        : formatMonthDay(date),
    )
    .join(', ');
}

function Contact({ item }: { item: ApplicantItem }) {
  const contact = contactOf(item.status, item.applicant.phone);
  if (contact.kind === 'tel') {
    return <PhoneLink phone={contact.phone} />;
  }
  return contact.text === '미등록' ? <p>연락처 미등록</p> : null;
}

function Review({ item }: { item: ApplicantItem }) {
  if (item.myReviewWritten === true) {
    return <p>평가 완료</p>;
  }
  if (item.reviewable === true) {
    return (
      <ButtonLink to={`/applications/${item.id}/review`} variant="secondary">
        평가
      </ButtonLink>
    );
  }
  return null;
}

function ApplicantStatus({
  item,
  emphasized,
  onEmphasized,
}: {
  item: ApplicantItem;
  emphasized: boolean;
  onEmphasized: () => void;
}) {
  return (
    <ImpactTarget active={emphasized} onDone={onEmphasized}>
      <StatusTag {...APPLICATION_STATUS[item.status]} />
    </ImpactTarget>
  );
}

function ApplicantControls({
  job,
  item,
  closedDates,
  onAction,
}: {
  job: JobDetail;
  item: ApplicantItem;
  closedDates: ReadonlySet<string>;
  onAction: (pending: Pending) => void;
}) {
  const actions = applicantActions(item.status, job, todayKst());
  const closed = hasClosedDate(item, closedDates);
  return (
    <>
      <Contact item={item} />
      {actions.accept !== 'hidden' && closed && <p>마감한 날짜가 있어요.</p>}
      {actions.attendance && (
        <ButtonLink to={`/my/applications/${item.id}/attendance`} variant="secondary">
          출근 체크
        </ButtonLink>
      )}
      <Review item={item} />
      {actions.reject && (
        <Button variant="secondary" size="lg" onClick={() => onAction({ kind: 'reject', item })}>
          거절
        </Button>
      )}
      {actions.accept !== 'hidden' && (
        <Button
          size="lg"
          disabled={actions.accept === 'disabled' || closed}
          onClick={() => onAction({ kind: 'accept', item })}
        >
          수락
        </Button>
      )}
      {actions.cancel && (
        <Button variant="ghost" onClick={() => onAction({ kind: 'cancel', item })}>
          취소
        </Button>
      )}
      <RowMenu
        size="md"
        items={[{ label: '신고하기', onSelect: () => onAction({ kind: 'report', item }) }]}
      />
    </>
  );
}

function ApplicantRow({
  job,
  item,
  emphasized,
  onEmphasized,
  onAction,
}: {
  job: JobDetail;
  item: ApplicantItem;
  emphasized: boolean;
  onEmphasized: () => void;
  onAction: (pending: Pending) => void;
}) {
  const { applicant } = item;
  const closedDates = closedDatesOf(job);
  return (
    <Row
      level={3}
      title={<PersonName person={applicant} />}
      note={personNotesOf(applicant)}
      detail={
        <NoteLine
          notes={[
            workDatesText(item, closedDates),
            ...(item.appliedAt === undefined ? [] : [`${formatRecentTime(item.appliedAt)} 지원`]),
            ...deadlineNotesOf(item),
          ]}
        />
      }
      end={
        <>
          <ApplicantStatus item={item} emphasized={emphasized} onEmphasized={onEmphasized} />
          <ApplicantControls job={job} item={item} closedDates={closedDates} onAction={onAction} />
        </>
      }
    />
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
  params: QueryValues<'/api/jobs/{id}/applications'>;
  filtered: boolean;
  page: number;
  onPage: (page: number) => void;
}) {
  const applicants = useApplicants(job.id, params);
  const [pending, setPending] = useState<Pending>(null);
  const [emphasizedId, setEmphasizedId] = useState<number | null>(null);
  const clearEmphasis = useCallback(() => setEmphasizedId(null), []);
  const shownIds = applicants.data?.content.map((item) => item.id);
  if (shownIds !== undefined && emphasizedId !== null && !shownIds.includes(emphasizedId)) {
    setEmphasizedId(null);
  }
  const close = () => setPending(null);
  const modals = (
    <>
      {pending?.kind === 'accept' && (
        <AcceptModal job={job} item={pending.item} onAccepted={setEmphasizedId} onClose={close} />
      )}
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
    </>
  );
  return (
    <>
      <ApplicantListView
        job={job}
        applicants={applicants}
        filtered={filtered}
        page={page}
        onPage={onPage}
        emphasizedId={emphasizedId}
        onEmphasized={clearEmphasis}
        onAction={setPending}
      />
      {modals}
    </>
  );
}

function ApplicantListView({
  job,
  applicants,
  filtered,
  page,
  onPage,
  emphasizedId,
  onEmphasized,
  onAction,
}: {
  job: JobDetail;
  applicants: ReturnType<typeof useApplicants>;
  filtered: boolean;
  page: number;
  onPage: (page: number) => void;
  emphasizedId: number | null;
  onEmphasized: () => void;
  onAction: (pending: Pending) => void;
}) {
  return (
    <QueryArea query={applicants} rows={4}>
      {(data) => {
        if (data.totalElements === 0) {
          return (
            <EmptyState
              message={filtered ? '조건에 맞는 지원자가 없어요.' : '아직 지원자가 없어요.'}
            />
          );
        }
        return (
          <ListBusy busy={applicants.isPlaceholderData}>
            <VStack gap={4}>
              <RowList label={job.title}>
                {data.content.map((item) => (
                  <ApplicantRow
                    key={item.id}
                    job={job}
                    item={item}
                    emphasized={emphasizedId === item.id}
                    onEmphasized={onEmphasized}
                    onAction={onAction}
                  />
                ))}
              </RowList>
              <p className="sub">{CONTACT_NOTICE}</p>
              <HStack justify="center">
                <Pagination page={page} totalPages={data.totalPages} onChange={onPage} />
              </HStack>
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
  );
}

function SeatsNeeded({ slot }: { slot: JobDetail['dateSlots'][number] | undefined }) {
  if (slot === undefined) {
    return <h2>모든 작업일</h2>;
  }
  const day = formatShortDay(slot.workDate);
  return (
    <h2>
      {slot.remaining > 0 ? (
        <>
          {`${day}, `}
          <strong>{`${slot.remaining}명`}</strong> 더 필요해요
        </>
      ) : (
        `${day}, 다 찼어요`
      )}
    </h2>
  );
}

function Applicants({ job }: { job: JobDetail }) {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const offersTab = search.get('tab') === 'offers';
  const headcount = job.headcount ?? 0;
  const changePage = usePageChange();
  const { status = '', sort = '', workDate } = query.values;
  const slot = job.dateSlots.find((candidate) => candidate.workDate === workDate);
  const listParams = (params: URLSearchParams) =>
    Object.fromEntries([...params].filter(([key]) => key !== 'workDate' || slot !== undefined));

  return (
    <>
      <PageHeader title="지원자 관리" />
      <Card label={job.title}>
        <section className="applicants-job" aria-label="공고 요약">
          <h2>
            <Link to={`/jobs/${job.id}`}>{job.title}</Link>
          </h2>
          <StatusTag {...JOB_STATUS[job.status]} />
          <p>{[job.regionName, workTimeOf(job), payText(job)].join(', ')}</p>
        </section>
        <section className="applicants-bar" aria-label="보기 설정">
          <Chips
            label="보기"
            options={TABS}
            value={offersTab ? 'offers' : 'applicants'}
            onChange={(value) => {
              if ((value === 'offers') !== offersTab) {
                setSearch(value === 'offers' ? { tab: 'offers' } : {});
              }
            }}
          />
          {!offersTab && (
            <>
              <MenuSelect
                label="상태"
                value={status}
                options={STATUS_OPTIONS}
                variant="ghost"
                format={({ label }) => `상태 ${label}`}
                onChange={(value) => setSearch(changeFilters(search, { status: value }))}
              />
              <MenuSelect
                label="정렬"
                value={sort}
                options={SORT_OPTIONS}
                variant="ghost"
                icon={<ArrowUpDown size={16} aria-hidden="true" />}
                onChange={(value) => setSearch(changeFilters(search, { sort: value }))}
              />
            </>
          )}
        </section>
        {offersTab && <SentOffersTab jobId={job.id} label={job.title} />}
        {!offersTab && (
          <>
            {sort === 'reliability' && (
              <p className="sub">
                최근 90일 노쇼가 적은 순, 완료가 많은 순, 지원이 빠른 순으로 보여요.
              </p>
            )}
            <SlotButtons
              slots={job.dateSlots}
              headcount={headcount}
              selected={slot?.workDate ?? null}
              onChange={(date) => setSearch(changeFilters(search, { workDate: date ?? '' }))}
            />
            <SeatsNeeded slot={slot} />
            {request.kind === 'ready' && (
              <ApplicantList
                job={job}
                params={listParams(request.params)}
                filtered={status !== '' || slot !== undefined}
                page={query.page}
                onPage={changePage}
              />
            )}
          </>
        )}
      </Card>
    </>
  );
}

function ApplicantsContent({ id }: { id: number }) {
  const detail = useJobDetail(id);
  const auth = useAuth();
  if (auth.status !== 'member') {
    return <SkeletonRows rows={5} />;
  }
  return (
    <QueryArea query={detail} rows={5} notFound={<JobNotFound />}>
      {(data) => {
        if (viewerOf(data, auth.me) !== 'owner') {
          return <Forbidden home="user" />;
        }
        return <Applicants job={data} />;
      }}
    </QueryArea>
  );
}

export function ApplicantsPage() {
  const { id } = useParams();
  return (
    <Page>
      {id !== undefined && isEntityId(id) ? <ApplicantsContent id={Number(id)} /> : <JobNotFound />}
    </Page>
  );
}
