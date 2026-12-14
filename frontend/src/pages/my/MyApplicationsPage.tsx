import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useCancelApplication } from '../../api/hooks/useApplications';
import {
  useDispute,
  useMyApplications,
  useSchedules,
  type ApplicationView,
  type ScheduleView,
} from '../../api/hooks/useMyApplications';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { ReasonModal } from '../../components/ReasonModal';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { PageHeader } from '../../components/PageHeader';
import { LINK, PAGE } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { formatDateTime, formatMonthDays, todayKst } from '../../lib/date';
import { formatWon } from '../../lib/format';
import { APPLICATION_STATUS, ATTENDANCE, CANCELED_BY } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { contactOf } from './applicantActions';
import { CheckInModal } from './CheckInModal';
import { myApplicationActions } from './myApplicationActions';
import { ScheduleNotes } from './ScheduleNotes';

const SCHEMA: ListSchema = {
  fields: { status: { kind: 'oneOf', values: Object.keys(APPLICATION_STATUS) } },
};

const COLUMNS = [
  '공고',
  '구인자',
  '작업 기간',
  '지원한 날짜',
  '일당',
  '상태',
  '지원 시각',
  '처리',
] as const;

const SCHEDULE_NOTICE = '근무 당일에 출근을 신고하면 노쇼 처리에 이의를 제기할 수 있어요.';

const ACCEPTED_CANCEL_NOTICE = '수락된 지원을 취소하면 노쇼 처리에 이의를 제기할 수 없어요.';

function CancelModal({ item, onClose }: { item: ApplicationView; onClose: () => void }) {
  const cancel = useCancelApplication();
  return (
    <Modal
      title="지원을 취소할까요?"
      description={
        <>
          <span className="block">취소한 지원은 되돌릴 수 없어요.</span>
          {item.status === 'ACCEPTED' && (
            <span className="mt-2 block">{ACCEPTED_CANCEL_NOTICE}</span>
          )}
        </>
      }
      cancelLabel="닫기"
      closeDisabled={cancel.isPending}
      onClose={onClose}
      actions={
        <Button
          pending={cancel.isPending}
          variant="danger"
          className="flex-1"
          disabled={cancel.isPending}
          onClick={() => cancel.mutate({ applicationId: item.id }, { onSettled: onClose })}
        >
          지원 취소
        </Button>
      }
    />
  );
}

function Contact({ item }: { item: ApplicationView }) {
  const contact = contactOf(item.status, item.poster?.phone);
  if (contact.kind === 'tel') {
    return (
      <a href={`tel:${contact.phone}`} className={LINK}>
        {contact.phone}
      </a>
    );
  }
  return contact.text === '미등록' ? <span className="text-text-sub">연락처 미등록</span> : null;
}

function StatusNote({ item }: { item: ApplicationView }) {
  if (item.status === 'REJECTED' && item.rejectReason) {
    return <p className="text-text-sub">{item.rejectReason}</p>;
  }
  if (item.status === 'CANCELED' && item.canceledBy) {
    const reason = item.cancelReason ? `: ${item.cancelReason}` : '';
    return <p className="text-text-sub">{`${CANCELED_BY[item.canceledBy]} 취소${reason}`}</p>;
  }
  if (item.status === 'APPLIED' && item.responseDeadline != null) {
    const [, month = 1, day = 1] = item.responseDeadline.split('-').map(Number);
    const until = item.responseDeadline === todayKst() ? '오늘' : `${month}월 ${day}일`;
    return <p className="text-sm text-text-sub">{`${until}까지 답이 없으면 취소돼요`}</p>;
  }
  return null;
}

function Review({ item }: { item: ApplicationView }) {
  if (item.myReviewWritten) {
    return <span className="text-text-sub">평가 완료</span>;
  }
  if (item.reviewable) {
    return (
      <Link to={`/applications/${item.id}/review`} className={LINK}>
        평가
      </Link>
    );
  }
  return null;
}

type Pending = { kind: 'checkIn' | 'dispute'; schedule: ScheduleView };

function DisputeModal({
  applicationId,
  schedule,
  onClose,
}: {
  applicationId: number;
  schedule: ScheduleView;
  onClose: () => void;
}) {
  const dispute = useDispute(applicationId);
  return (
    <ReasonModal
      title="노쇼 처리에 이의를 제기할까요?"
      description="관리자가 출근 신고 기록과 이의 사유를 보고 판정해요. 이의가 기각되면 작업자 감점이 하나 더 붙어요."
      label="이의 사유"
      mode="required"
      confirmLabel="이의 제기"
      pending={dispute.isPending}
      onConfirm={(reason, options) =>
        dispute.mutate(
          { scheduleId: schedule.id, reason },
          { onSuccess: options.onSuccess, onError: options.onError },
        )
      }
      onClose={onClose}
    />
  );
}

function Schedules({ applicationId }: { applicationId: number }) {
  const schedules = useSchedules(applicationId, true);
  const [pending, setPending] = useState<Pending | null>(null);
  if (schedules.isPending) {
    return <SkeletonRows rows={2} />;
  }
  if (schedules.isError) {
    return <AreaError error={schedules.error} onRetry={() => void schedules.refetch()} />;
  }
  const close = () => setPending(null);
  return (
    <div className="flex flex-col gap-3">
      <ul aria-label="근무일" className="flex flex-col gap-2">
        {schedules.data.map((schedule) => (
          <li key={schedule.id} className="flex flex-wrap items-center gap-3">
            <span className="tabular-nums">{schedule.workDate}</span>
            <Badge {...ATTENDANCE[schedule.attendance]} />
            <ScheduleNotes schedule={schedule} />
            {schedule.checkinAvailable && (
              <Button
                variant="secondary"
                size="sm"
                onClick={() => setPending({ kind: 'checkIn', schedule })}
              >
                출근 신고
              </Button>
            )}
            {schedule.disputable && (
              <Button
                variant="outline"
                size="sm"
                onClick={() => setPending({ kind: 'dispute', schedule })}
              >
                이의 제기
              </Button>
            )}
          </li>
        ))}
      </ul>
      <p className="text-sm text-text-sub">{SCHEDULE_NOTICE}</p>
      {pending?.kind === 'checkIn' && (
        <CheckInModal applicationId={applicationId} schedule={pending.schedule} onClose={close} />
      )}
      {pending?.kind === 'dispute' && (
        <DisputeModal applicationId={applicationId} schedule={pending.schedule} onClose={close} />
      )}
    </div>
  );
}

function ApplicationRow({
  item,
  onCancel,
}: {
  item: ApplicationView;
  onCancel: (item: ApplicationView) => void;
}) {
  const [open, setOpen] = useState(false);
  const actions = myApplicationActions(item.status, item.job.lastWorkDate, todayKst());
  return (
    <>
      <tr>
        <Td>
          <Link to={`/jobs/${item.job.id}`} className={LINK}>
            {item.job.title}
          </Link>
        </Td>
        <Td>
          <div className="flex flex-wrap items-center gap-2">
            <span>{item.poster?.name ?? '-'}</span>
            <Contact item={item} />
          </div>
        </Td>
        <Td>{`${item.job.firstWorkDate}~${item.job.lastWorkDate}`}</Td>
        <Td>{formatMonthDays(item.workDates)}</Td>
        <Td>{formatWon(item.job.dailyWage)}</Td>
        <Td>
          <Badge {...APPLICATION_STATUS[item.status]} />
          <StatusNote item={item} />
        </Td>
        <Td>{item.appliedAt === undefined ? '-' : formatDateTime(item.appliedAt)}</Td>
        <Td>
          <div className="flex flex-wrap items-center gap-2">
            {actions.cancel && (
              <Button variant="outline" size="sm" onClick={() => onCancel(item)}>
                취소
              </Button>
            )}
            {actions.schedules && (
              <Button
                variant="secondary"
                size="sm"
                aria-expanded={open}
                onClick={() => setOpen(!open)}
              >
                근무일
              </Button>
            )}
            <Review item={item} />
          </div>
        </Td>
      </tr>
      {open && actions.schedules && (
        <tr>
          <Td colSpan={COLUMNS.length}>
            <Schedules applicationId={item.id} />
          </Td>
        </tr>
      )}
    </>
  );
}

function ApplicationList({
  params,
  filtered,
  page,
  onPage,
}: {
  params: Readonly<Record<string, string>>;
  filtered: boolean;
  page: number;
  onPage: (page: number) => void;
}) {
  const applications = useMyApplications(params);
  const [canceling, setCanceling] = useState<ApplicationView | null>(null);
  if (applications.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (applications.isError) {
    return <AreaError error={applications.error} onRetry={() => void applications.refetch()} />;
  }
  if (applications.data.totalElements === 0) {
    return filtered ? (
      <EmptyState message="조건에 맞는 지원이 없어요." />
    ) : (
      <EmptyState message="지원한 공고가 없어요." link={{ to: '/jobs', label: '공고 찾기' }} />
    );
  }
  const pastLastPage = applications.data.content.length === 0;
  return (
    <div className="flex flex-col gap-4">
      {!pastLastPage && (
        <Table columns={COLUMNS}>
          {applications.data.content.map((item) => (
            <ApplicationRow key={item.id} item={item} onCancel={setCanceling} />
          ))}
        </Table>
      )}
      <div className="flex justify-center">
        <Pagination page={page} totalPages={applications.data.totalPages} onChange={onPage} />
      </div>
      {canceling !== null && <CancelModal item={canceling} onClose={() => setCanceling(null)} />}
    </div>
  );
}

export function MyApplicationsPage() {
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
    <div className={PAGE}>
      <PageHeader title="내 지원" />
      <Select
        label="상태"
        name="status"
        size="medium"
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
      {request.kind === 'ready' && (
        <ApplicationList
          params={Object.fromEntries(request.params)}
          filtered={query.values.status !== undefined}
          page={query.page}
          onPage={changePage}
        />
      )}
    </div>
  );
}
