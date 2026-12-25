import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { List, ListItem } from '@astryxdesign/core/List';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  isAwaitingPoster,
  useCancelApplication,
  useCancelRemaining,
} from '../../api/hooks/useApplications';
import {
  useDispute,
  useMyApplications,
  useSchedules,
  type ApplicationView,
  type ScheduleView,
} from '../../api/hooks/useMyApplications';
import { QueryArea } from '../../components/QueryArea';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { MobileDetail, MobileList, MobileListItem } from '../../components/MobileList';
import { ReasonModal } from '../../components/ReasonModal';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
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
import { usePageChange } from '../../lib/usePageChange';
import { Lines } from '../../components/Lines';

const SCHEMA: ListSchema = {
  fields: { status: { kind: 'oneOf', values: Object.keys(APPLICATION_STATUS) } },
};

const COLUMNS = [
  '공고',
  '구인자',
  '작업 기간',
  '지원한 날짜',
  { label: '일당', align: 'end' },
  '상태',
  '지원 시각',
  '처리',
] as const;

const SCHEDULE_NOTICE =
  '근무 당일에 출근을 신고하면 노쇼로 처리된 날부터 3일 뒤까지 이의를 제기할 수 있어요.';

const ACCEPTED_CANCEL_NOTICE = '수락된 지원을 취소하면 노쇼 처리에 이의를 제기할 수 없어요.';

const REMAINING_NOTICE =
  '구인자가 지난 근무를 아직 처리하지 않아 지원 전체는 취소할 수 없어요. 오늘부터 남은 근무만 취소할 수 있어요. 취소한 날은 되돌릴 수 없어요.';

function CancelRemainingModal({
  applicationId,
  onClose,
}: {
  applicationId: number;
  onClose: () => void;
}) {
  const cancel = useCancelRemaining();
  return (
    <Modal
      title="남은 날만 취소할까요?"
      description={REMAINING_NOTICE}
      cancelLabel="닫기"
      closeDisabled={cancel.isPending}
      onClose={onClose}
      action={{
        label: '남은 날 취소',
        destructive: true,
        pending: cancel.isPending,
        onAction: () => cancel.mutate(applicationId, { onSettled: onClose }),
      }}
    />
  );
}

function CancelModal({ item, onClose }: { item: ApplicationView; onClose: () => void }) {
  const [blocked, setBlocked] = useState(false);
  const canCancelRemaining = (error: unknown) =>
    isAwaitingPoster(error) && (item.workDates ?? []).some((date) => date >= todayKst());
  const cancel = useCancelApplication('action', canCancelRemaining);
  if (blocked) {
    return <CancelRemainingModal applicationId={item.id} onClose={onClose} />;
  }
  return (
    <Modal
      title="지원을 취소할까요?"
      description={
        item.status === 'ACCEPTED'
          ? `취소한 지원은 되돌릴 수 없어요. ${ACCEPTED_CANCEL_NOTICE}`
          : '취소한 지원은 되돌릴 수 없어요.'
      }
      cancelLabel="닫기"
      closeDisabled={cancel.isPending}
      onClose={onClose}
      action={{
        label: '지원 취소',
        destructive: true,
        pending: cancel.isPending,
        onAction: () =>
          cancel.mutate(
            { applicationId: item.id },
            {
              onSuccess: onClose,
              onError: (error) => (canCancelRemaining(error) ? setBlocked(true) : onClose()),
            },
          ),
      }}
    />
  );
}

function Contact({ item, isDetail = false }: { item: ApplicationView; isDetail?: boolean }) {
  const contact = contactOf(item.status, item.poster?.phone);
  if (contact.kind === 'tel') {
    return <Link href={`tel:${contact.phone}`}>{contact.phone}</Link>;
  }
  if (contact.text !== '미등록') {
    return null;
  }
  return isDetail ? (
    <MobileDetail>연락처 미등록</MobileDetail>
  ) : (
    <Text color="secondary">연락처 미등록</Text>
  );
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

function StatusNote({ item }: { item: ApplicationView }) {
  const reason = reasonNoteOf(item);
  if (reason !== null) {
    return <Lines text={reason} color="secondary" />;
  }
  const deadline = deadlineNoteOf(item);
  if (deadline !== null) {
    return (
      <Text as="p" type="body" size="sm" color="secondary">
        {deadline}
      </Text>
    );
  }
  return null;
}

function Review({ item }: { item: ApplicationView }) {
  if (item.myReviewWritten) {
    return <Text color="secondary">평가 완료</Text>;
  }
  if (item.reviewable) {
    return <Link href={`/applications/${item.id}/review`}>평가</Link>;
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
        <VStack gap={3}>
          <List aria-label="근무일">
            {data.map((schedule) => (
              <ListItem
                key={schedule.id}
                label={
                  <HStack gap={3} wrap="wrap" align="center">
                    <Text>{schedule.workDate}</Text>
                    <Badge {...ATTENDANCE[schedule.attendance]} />
                    <ScheduleNotes schedule={schedule} />
                    {schedule.checkinAvailable && (
                      <Button
                        variant="secondary"
                        size="sm"
                        onClick={() => onPick({ kind: 'checkIn', schedule })}
                      >
                        출근 신고
                      </Button>
                    )}
                    {schedule.disputable && (
                      <Button
                        variant="outline"
                        size="sm"
                        onClick={() => onPick({ kind: 'dispute', schedule })}
                      >
                        이의 제기
                      </Button>
                    )}
                  </HStack>
                }
              />
            ))}
          </List>
          <Text as="p" type="body" size="sm" color="secondary">
            {SCHEDULE_NOTICE}
          </Text>
        </VStack>
      )}
    </QueryArea>
  );
}

function ApplicationActions({
  item,
  open,
  onCancel,
  onToggle,
}: {
  item: ApplicationView;
  open: boolean;
  onCancel: (item: ApplicationView) => void;
  onToggle: () => void;
}) {
  const actions = myApplicationActions(item.status, item.job.lastWorkDate, todayKst());
  return (
    <>
      {actions.cancel && (
        <Button variant="outline" size="sm" onClick={() => onCancel(item)}>
          취소
        </Button>
      )}
      {actions.schedules && (
        <Button variant="secondary" size="sm" aria-expanded={open} onClick={onToggle}>
          근무일
        </Button>
      )}
      <Review item={item} />
    </>
  );
}

function hasApplicationActions(item: ApplicationView): boolean {
  const actions = myApplicationActions(item.status, item.job.lastWorkDate, todayKst());
  return actions.cancel || actions.schedules || item.reviewable || item.myReviewWritten;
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
  return (
    <>
      <TableRow>
        <Td wrap>
          <Link href={`/jobs/${item.job.id}`}>{item.job.title}</Link>
        </Td>
        <Td>
          <HStack gap={2} align="center">
            <Text>{item.poster?.name ?? '-'}</Text>
            <Contact item={item} />
          </HStack>
        </Td>
        <Td numeric>{`${item.job.firstWorkDate}~${item.job.lastWorkDate}`}</Td>
        <Td wrap>{formatMonthDays(item.workDates)}</Td>
        <Td align="end">{formatWon(item.job.dailyWage)}</Td>
        <Td wrap>
          <VStack gap={1}>
            <Badge {...APPLICATION_STATUS[item.status]} />
            <StatusNote item={item} />
          </VStack>
        </Td>
        <Td numeric>{item.appliedAt === undefined ? '-' : formatDateTime(item.appliedAt)}</Td>
        <Td>
          <HStack gap={2} align="center">
            <ApplicationActions item={item} open={open} onCancel={onCancel} onToggle={onToggle} />
          </HStack>
        </Td>
      </TableRow>
      {open && actions.schedules && (
        <TableRow>
          <Td colSpan={COLUMNS.length}>
            <Schedules applicationId={item.id} onPick={(pending) => onPick(item.id, pending)} />
          </Td>
        </TableRow>
      )}
    </>
  );
}

function ApplicationItem({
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
  const note = statusNoteOf(item);
  return (
    <MobileListItem
      title={
        <Link href={`/jobs/${item.job.id}`} color="primary" weight="bold">
          {item.job.title}
        </Link>
      }
      status={<Badge {...APPLICATION_STATUS[item.status]} />}
      amount={`일당 ${formatWon(item.job.dailyWage)}`}
      details={[
        formatMonthDays(item.workDates),
        item.poster?.name,
        <Contact item={item} isDetail />,
        note === null ? null : <Lines text={note} type="body" size="sm" color="secondary" />,
      ]}
      actions={
        hasApplicationActions(item) ? (
          <ApplicationActions item={item} open={open} onCancel={onCancel} onToggle={onToggle} />
        ) : null
      }
    >
      {open && actions.schedules && (
        <Schedules applicationId={item.id} onPick={(pending) => onPick(item.id, pending)} />
      )}
    </MobileListItem>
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
  const narrow = useMediaQuery('(max-width: 820px)');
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
              {!pastLastPage &&
                (narrow ? (
                  <MobileList label="내 지원">
                    {data.content.map((item) => (
                      <ApplicationItem
                        key={item.id}
                        item={item}
                        open={expandedIds.has(item.id)}
                        onToggle={() => onToggle(item.id)}
                        onCancel={onCancel}
                        onPick={onPick}
                      />
                    ))}
                  </MobileList>
                ) : (
                  <Table columns={COLUMNS}>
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
                  </Table>
                ))}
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
      <HStack>
        <Select
          label="상태"
          name="status"
          size="medium"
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
      </HStack>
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
