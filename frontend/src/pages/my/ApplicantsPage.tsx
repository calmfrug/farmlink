import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { List, ListItem } from '@astryxdesign/core/List';
import { Section } from '@astryxdesign/core/Section';
import { Tab, TabList } from '@astryxdesign/core/TabList';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { useCallback, useId, useState } from 'react';
import { useParams, useSearchParams } from 'react-router-dom';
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
import { GradeToken } from '../../components/GradeToken';
import { Button } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Forbidden } from '../../components/Forbidden';
import { ImpactTarget } from '../../components/ImpactTarget';
import { MobileList, MobileListItem } from '../../components/MobileList';
import { Pagination } from '../../components/Pagination';
import { ReasonModal } from '../../components/ReasonModal';
import { ReportModal } from '../../components/ReportModal';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { RowMenu } from '../../components/RowMenu';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { formatDateTime, formatMonthDay, formatMonthDays, todayKst } from '../../lib/date';
import { errorView } from '../../lib/errors';
import { formatRating, ratingDetail } from '../../lib/format';
import { useHitstop } from '../../lib/impact';
import { APPLICATION_STATUS, JOB_STATUS } from '../../lib/labels';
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
  { label: '완료', align: 'end' },
  { label: '노쇼', align: 'end' },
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
  switch (contact.kind) {
    case 'tel':
      return <Link href={`tel:${contact.phone}`}>{contact.phone}</Link>;
    case 'text':
      return contact.text;
  }
}

function Review({ item }: { item: ApplicantItem }) {
  if (item.myReviewWritten === true) {
    return <Text color="secondary">평가 완료</Text>;
  }
  if (item.reviewable === true) {
    return <Link href={`/applications/${item.id}/review`}>평가</Link>;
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
      <Badge {...APPLICATION_STATUS[item.status]} />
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
      {actions.accept !== 'hidden' && (
        <Button
          variant="secondary"
          size="sm"
          disabled={actions.accept === 'disabled' || closed}
          onClick={() => onAction({ kind: 'accept', item })}
        >
          수락
        </Button>
      )}
      {actions.accept !== 'hidden' && closed && (
        <Text color="secondary">마감한 날짜가 있어요.</Text>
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
      {actions.attendance && <Link href={`/my/applications/${item.id}/attendance`}>출근 체크</Link>}
      <Review item={item} />
      <RowMenu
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
    <TableRow>
      <Td>
        <Link href={`/members/${applicant.id}`}>{applicant.name}</Link>
      </Td>
      <Td>
        <GradeToken code={applicant.gradeCode} />
      </Td>
      <Td numeric>{formatRating(applicant.avgRating)}</Td>
      <Td align="end">{applicant.completedCount ?? 0}</Td>
      <Td align="end">{applicant.noShowCount90d ?? 0}</Td>
      <Td>{workDatesText(item, closedDates)}</Td>
      <Td>
        <ApplicantStatus item={item} emphasized={emphasized} onEmphasized={onEmphasized} />
      </Td>
      <Td numeric>{item.appliedAt === undefined ? '-' : formatDateTime(item.appliedAt)}</Td>
      <Td numeric>{responseDeadlineText(item)}</Td>
      <Td>
        <Contact item={item} />
      </Td>
      <Td>
        <HStack gap={2} align="center">
          <ApplicantControls job={job} item={item} closedDates={closedDates} onAction={onAction} />
        </HStack>
      </Td>
    </TableRow>
  );
}

function contactDetailOf(contact: ReturnType<typeof contactOf>) {
  if (contact.kind === 'tel') {
    return <Link href={`tel:${contact.phone}`}>{contact.phone}</Link>;
  }
  return contact.text === '미등록' ? '연락처 미등록' : null;
}

function ApplicantItem({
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
  const deadline = responseDeadlineText(item);
  const contact = contactOf(item.status, applicant.phone);
  return (
    <MobileListItem
      title={
        <>
          <Link href={`/members/${applicant.id}`} color="primary" weight="bold">
            {applicant.name}
          </Link>
          <GradeToken code={applicant.gradeCode} />
        </>
      }
      status={<ApplicantStatus item={item} emphasized={emphasized} onEmphasized={onEmphasized} />}
      details={[
        ratingDetail(applicant.avgRating),
        `완료 ${applicant.completedCount ?? 0}`,
        `노쇼 ${applicant.noShowCount90d ?? 0}`,
        workDatesText(item, closedDates),
        deadline === '-' ? null : deadline,
        contactDetailOf(contact),
      ]}
      actions={[
        <ApplicantControls job={job} item={item} closedDates={closedDates} onAction={onAction} />,
      ]}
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
  params: ApplicantsParams;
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
  const narrow = useMediaQuery('(max-width: 820px)');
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
  return (
    <ListBusy busy={applicants.isPlaceholderData}>
      <VStack gap={4}>
        {narrow ? (
          <MobileList label={job.title}>
            {applicants.data.content.map((item) => (
              <ApplicantItem
                key={item.id}
                job={job}
                item={item}
                emphasized={emphasizedId === item.id}
                onEmphasized={onEmphasized}
                onAction={onAction}
              />
            ))}
          </MobileList>
        ) : (
          <Table columns={COLUMNS}>
            {applicants.data.content.map((item) => (
              <ApplicantRow
                key={item.id}
                job={job}
                item={item}
                emphasized={emphasizedId === item.id}
                onEmphasized={onEmphasized}
                onAction={onAction}
              />
            ))}
          </Table>
        )}
        <Text type="body" size="sm" color="secondary" as="p">
          {CONTACT_NOTICE}
        </Text>
        <HStack justify="center">
          <Pagination page={page} totalPages={applicants.data.totalPages} onChange={onPage} />
        </HStack>
      </VStack>
    </ListBusy>
  );
}

function Applicants({ job }: { job: JobDetail }) {
  const [search, setSearch] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);
  const offersTab = search.get('tab') === 'offers';
  const headcount = job.headcount ?? 0;
  const panelId = useId();

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <>
      <Section role="region" aria-label="공고 요약" variant="transparent" padding={0}>
        <VStack gap={2}>
          <PageHeader title={job.title} badge={<Badge {...JOB_STATUS[job.status]} />} />
          <List>
            {job.dateSlots.map((slot) => (
              <ListItem
                key={slot.workDate}
                label={`${formatMonthDay(slot.workDate)} 수락 ${slot.acceptedCount} / 모집 ${headcount}명${slot.remaining === 0 ? ' (마감)' : ''}`}
              />
            ))}
          </List>
        </VStack>
      </Section>
      <TabList
        role="tablist"
        aria-label="보기"
        value={offersTab ? 'offers' : 'applicants'}
        onChange={(value) => {
          if ((value === 'offers') !== offersTab) {
            setSearch(value === 'offers' ? { tab: 'offers' } : {});
          }
        }}
      >
        <Tab value="applicants" label="지원자" panelId={panelId} />
        <Tab value="offers" label="보낸 제안" panelId={panelId} />
      </TabList>
      <VStack gap={6} id={panelId} role="tabpanel">
        {offersTab && <SentOffersTab jobId={job.id} label={job.title} />}
        {!offersTab && (
          <HStack gap={4} wrap="wrap" align="start">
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
            <VStack gap={2}>
              <Select
                label="정렬"
                name="sort"
                size="medium"
                value={query.values.sort ?? ''}
                onChange={(event) => setSearch(changeFilters(search, { sort: event.target.value }))}
              >
                <option value="">지원순</option>
                <option value="reliability">신뢰도순</option>
              </Select>
              {query.values.sort === 'reliability' && (
                <Text type="body" size="sm" color="secondary" as="p">
                  최근 90일 노쇼가 적은 순, 완료가 많은 순, 지원이 빠른 순으로 보여요.
                </Text>
              )}
            </VStack>
          </HStack>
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
      </VStack>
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
    <Page>
      {id !== undefined && isEntityId(id) ? <ApplicantsContent id={Number(id)} /> : <JobNotFound />}
    </Page>
  );
}
