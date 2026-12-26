import { HStack, VStack } from '@astryxdesign/core/Layout';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  useDispute,
  useMyApplications,
  useSchedules,
  type ApplicationView,
  type ScheduleView,
} from '../../api/hooks/useMyApplications';
import type { QueryValues } from '../../api/paths';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { ButtonLink } from '../../components/ButtonLink';
import { CancelApplicationModal } from '../../components/CancelApplicationModal';
import { Chips } from '../../components/Chips';
import { DayMark } from '../../components/DayMark';
import { ReasonModal } from '../../components/ReasonModal';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Row, RowList } from '../../components/RowList';
import { StatusTag } from '../../components/StatusTag';
import { formatMonthDays, todayKst } from '../../lib/date';
import { APPLICATION_STATUS, ATTENDANCE, CANCELED_BY } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { payText } from '../../lib/workTime';
import { contactOf } from './applicantActions';
import { CheckInModal } from './CheckInModal';
import { myApplicationActions } from './myApplicationActions';
import { ScheduleNotes } from './ScheduleNotes';
import { TodayWork } from './TodayWork';
import { usePageChange } from '../../lib/usePageChange';
import { Lines } from '../../components/Lines';

const SCHEMA: ListSchema<'/api/applications/mine'> = {
  fields: { status: { kind: 'oneOf', values: Object.keys(APPLICATION_STATUS) } },
};

const STATUS_OPTIONS = [
  { value: '', label: '전체' },
  ...Object.entries(APPLICATION_STATUS).map(([value, { label }]) => ({ value, label })),
];

const SCHEDULE_NOTICE =
  '근무 당일에 출근을 신고하면 노쇼로 처리된 날부터 3일 뒤까지 이의를 제기할 수 있어요.';

const ACCEPTED_CANCEL_NOTICE = '수락된 지원을 취소하면 노쇼 처리에 이의를 제기할 수 없어요.';

function CancelModal({ item, onClose }: { item: ApplicationView; onClose: () => void }) {
  return (
    <CancelApplicationModal
      applicationId={item.id}
      workDates={item.workDates ?? []}
      description={
        item.status === 'ACCEPTED'
          ? `취소한 지원은 되돌릴 수 없어요. ${ACCEPTED_CANCEL_NOTICE}`
          : '취소한 지원은 되돌릴 수 없어요.'
      }
      onClose={onClose}
    />
  );
}

function Contact({ item }: { item: ApplicationView }) {
  const contact = contactOf(item.status, item.poster?.phone);
  return contact.kind === 'tel' ? (
    <a className="phone-link" href={`tel:${contact.phone}`}>
      {contact.phone}
    </a>
  ) : (
    '연락처 미등록'
  );
}

function hasContact(item: ApplicationView): boolean {
  const contact = contactOf(item.status, item.poster?.phone);
  return contact.kind === 'tel' || contact.text === '미등록';
}

function deadlineNoteOf(item: ApplicationView): string | null {
  if (item.status !== 'APPLIED' || item.responseDeadline == null) {
    return null;
  }
  const [, month = 1, day = 1] = item.responseDeadline.split('-').map(Number);
  const until = item.responseDeadline === todayKst() ? '오늘' : `${month}월 ${day}일`;
  return `${until}까지 답이 없으면 취소돼요`;
}

function reasonNoteOf(item: ApplicationView): string | null {
  if (item.status === 'REJECTED' && item.rejectReason) {
    return item.rejectReason;
  }
  if (item.status === 'CANCELED' && item.canceledBy) {
    const reason = item.cancelReason ? `: ${item.cancelReason}` : '';
    return `${CANCELED_BY[item.canceledBy]} 취소${reason}`;
  }
  return null;
}

function statusNoteOf(item: ApplicationView): string | null {
  return reasonNoteOf(item) ?? deadlineNoteOf(item);
}

function Review({ item }: { item: ApplicationView }) {
  if (item.myReviewWritten) {
    return <p>평가 완료</p>;
  }
  if (item.reviewable) {
    return (
      <ButtonLink to={`/applications/${item.id}/review`} variant="secondary">
        평가
      </ButtonLink>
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

function Schedules({
  applicationId,
  onPick,
}: {
  applicationId: number;
  onPick: (pending: Pending) => void;
}) {
  const schedules = useSchedules(applicationId, true);
  return (
    <QueryArea query={schedules} rows={2}>
      {(data) => (
        <ul className="work-schedules" aria-label="근무일">
          {data.map((schedule) => (
            <li key={schedule.id}>
              <b>{schedule.workDate}</b>
              <StatusTag {...ATTENDANCE[schedule.attendance]} />
              <ScheduleNotes schedule={schedule} />
              {schedule.checkinAvailable && (
                <Button size="sm" onClick={() => onPick({ kind: 'checkIn', schedule })}>
                  출근 신고
                </Button>
              )}
              {schedule.disputable && (
                <Button size="sm" onClick={() => onPick({ kind: 'dispute', schedule })}>
                  이의 제기
                </Button>
              )}
            </li>
          ))}
        </ul>
      )}
    </QueryArea>
  );
}

function ApplicationRow({
  item,
  open,
  onToggle,
  onCancel,
  onPick,
}: {
  item: ApplicationView;
  open: boolean;
  onToggle: () => void;
  onCancel: (item: ApplicationView) => void;
  onPick: (applicationId: number, pending: Pending) => void;
}) {
  const actions = myApplicationActions(item.status, item.job.lastWorkDate, todayKst());
  const statusNote = statusNoteOf(item);
  return (
    <Row
      start={<DayMark date={item.workDates[0] ?? item.job.firstWorkDate} />}
      title={<Link to={`/jobs/${item.job.id}`}>{item.job.title}</Link>}
      note={[
        item.poster?.name ?? '-',
        ...(hasContact(item) ? [<Contact key="contact" item={item} />] : []),
        formatMonthDays(item.workDates),
        payText(item.job),
      ]}
      detail={statusNote !== null && <Lines text={statusNote} />}
      end={
        <>
          <StatusTag {...APPLICATION_STATUS[item.status]} />
          {actions.schedules && (
            <Button variant="secondary" aria-expanded={open} onClick={onToggle}>
              근무일
            </Button>
          )}
          {actions.cancel && (
            <Button variant="secondary" onClick={() => onCancel(item)}>
              취소
            </Button>
          )}
          <Review item={item} />
        </>
      }
      below={
        open && actions.schedules ? (
          <Schedules applicationId={item.id} onPick={(pending) => onPick(item.id, pending)} />
        ) : undefined
      }
    />
  );
}

function ApplicationList({
  params,
  filtered,
  page,
  onPage,
}: {
  params: QueryValues<'/api/applications/mine'>;
  filtered: boolean;
  page: number;
  onPage: (page: number) => void;
}) {
  const applications = useMyApplications(params);
  const [canceling, setCanceling] = useState<ApplicationView | null>(null);
  const [acting, setActing] = useState<{ applicationId: number; pending: Pending } | null>(null);
  const [expandedIds, setExpandedIds] = useState<ReadonlySet<number>>(() => new Set());
  const close = () => setActing(null);
  function toggleExpanded(id: number): void {
    setExpandedIds((current) => {
      const next = new Set(current);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  }
  return (
    <>
      <ApplicationListView
        applications={applications}
        filtered={filtered}
        page={page}
        onPage={onPage}
        expandedIds={expandedIds}
        onToggle={toggleExpanded}
        onCancel={setCanceling}
        onPick={(applicationId, pending) => setActing({ applicationId, pending })}
      />
      {canceling !== null && <CancelModal item={canceling} onClose={() => setCanceling(null)} />}
      {acting?.pending.kind === 'checkIn' && (
        <CheckInModal
          applicationId={acting.applicationId}
          schedule={acting.pending.schedule}
          onClose={close}
        />
      )}
      {acting?.pending.kind === 'dispute' && (
        <DisputeModal
          applicationId={acting.applicationId}
          schedule={acting.pending.schedule}
          onClose={close}
        />
      )}
    </>
  );
}

function ApplicationListView({
  applications,
  filtered,
  page,
  onPage,
  expandedIds,
  onToggle,
  onCancel,
  onPick,
}: {
  applications: ReturnType<typeof useMyApplications>;
  filtered: boolean;
  page: number;
  onPage: (page: number) => void;
  expandedIds: ReadonlySet<number>;
  onToggle: (id: number) => void;
  onCancel: (item: ApplicationView) => void;
  onPick: (applicationId: number, pending: Pending) => void;
}) {
  return (
    <QueryArea query={applications} rows={4}>
      {(data) => {
        if (data.totalElements === 0) {
          return filtered ? (
            <EmptyState message="조건에 맞는 지원이 없어요." />
          ) : (
            <EmptyState
              message="지원한 공고가 없어요."
              link={{ to: '/jobs', label: '공고 찾기' }}
            />
          );
        }
        const pastLastPage = data.content.length === 0;
        return (
          <ListBusy busy={applications.isPlaceholderData}>
            <VStack gap={4}>
              {!pastLastPage && (
                <RowList label="내 지원">
                  {data.content.map((item) => (
                    <ApplicationRow
                      key={item.id}
                      item={item}
                      open={expandedIds.has(item.id)}
                      onToggle={() => onToggle(item.id)}
                      onCancel={onCancel}
                      onPick={onPick}
                    />
                  ))}
                </RowList>
              )}
              {!pastLastPage && <p className="sub">{SCHEDULE_NOTICE}</p>}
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

export function MyApplicationsPage() {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const changePage = usePageChange();

  return (
    <Page>
      <PageHeader title="내 지원" />
      <TodayWork />
      <Chips
        label="상태"
        options={STATUS_OPTIONS}
        value={query.values.status ?? ''}
        onChange={(status) => setSearch(changeFilters(search, { status }))}
      />
      {request.kind === 'ready' && (
        <ApplicationList
          params={Object.fromEntries(request.params)}
          filtered={query.values.status !== undefined}
          page={query.page}
          onPage={changePage}
        />
      )}
    </Page>
  );
}
