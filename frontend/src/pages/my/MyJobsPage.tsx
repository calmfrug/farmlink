import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import {
  useCancelJob,
  useDeleteJob,
  useMyJobs,
  type MyJob,
  type MyJobsParams,
} from '../../api/hooks/useMyJobs';
import { QueryArea } from '../../components/QueryArea';
import { Badge, BlindedBadge } from '../../components/Badge';
import { LinkButton } from '../../components/Button';
import { MobileList, MobileListItem } from '../../components/MobileList';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { ReasonModal } from '../../components/ReasonModal';
import { FilterChips } from '../../components/FilterChips';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { RowMenu, type RowMenuItem } from '../../components/RowMenu';
import { ListBusy } from '../../components/ListBusy';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { formatDate, todayKst } from '../../lib/date';
import { formatWon } from '../../lib/format';
import { JOB_STATUS } from '../../lib/labels';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { myJobActions } from './myJobActions';

const SCHEMA: ListSchema = {
  fields: { status: { kind: 'oneOf', values: Object.keys(JOB_STATUS) } },
};

const STATUS_OPTIONS = [
  { value: '', label: '전체' },
  ...Object.entries(JOB_STATUS).map(([value, { label }]) => ({ value, label })),
];

const COLUMNS = [
  '제목',
  '상태',
  '작업 기간',
  { label: '남은 인원', align: 'end' },
  { label: '일당', align: 'end' },
  '등록일',
  '관리',
] as const;

type Pending = { kind: 'delete' | 'cancel'; jobId: number } | null;

function DeleteModal({ jobId, onClose }: { jobId: number; onClose: () => void }) {
  const remove = useDeleteJob();
  return (
    <Modal
      title="공고를 삭제할까요?"
      description="삭제한 공고는 되돌릴 수 없어요."
      cancelLabel="닫기"
      closeDisabled={remove.isPending}
      onClose={onClose}
      action={{
        label: '삭제',
        destructive: true,
        pending: remove.isPending,
        onAction: () => remove.mutate(jobId, { onSettled: onClose }),
      }}
    />
  );
}

function CancelModal({ jobId, onClose }: { jobId: number; onClose: () => void }) {
  const cancel = useCancelJob();
  return (
    <ReasonModal
      title="공고를 취소할까요?"
      description="공고를 취소하면 지원 건과 남은 근무가 함께 취소돼요."
      label="취소 사유"
      mode="required"
      confirmLabel="공고 취소"
      pending={cancel.isPending}
      onConfirm={(reason, options) => cancel.mutate({ jobId, reason }, options)}
      onClose={onClose}
    />
  );
}

function JobStatus({ job }: { job: MyJob }) {
  return (
    <HStack gap={2} align="center" wrap="wrap">
      <Badge {...JOB_STATUS[job.status]} />
      <BlindedBadge post={job} />
    </HStack>
  );
}

function HiddenJobNotice({ job }: { job: MyJob }) {
  return (
    <Text
      type="body"
      size="sm"
      color="secondary"
    >{`관리자가 내린 공고예요. 사유: ${job.hiddenReason ?? '-'}`}</Text>
  );
}

function JobActions({ job, onAction }: { job: MyJob; onAction: (pending: Pending) => void }) {
  const actions = myJobActions(job, todayKst());
  const navigate = useNavigate();
  const menuItems: RowMenuItem[] = [];
  if (actions.edit) {
    menuItems.push({ label: '수정', onSelect: () => void navigate(`/jobs/${job.id}/edit`) });
  }
  if (actions.delete) {
    menuItems.push({
      label: '삭제',
      critical: true,
      onSelect: () => onAction({ kind: 'delete', jobId: job.id }),
    });
  }
  if (actions.cancel) {
    menuItems.push({
      label: '취소',
      critical: true,
      onSelect: () => onAction({ kind: 'cancel', jobId: job.id }),
    });
  }
  return (
    <>
      {actions.applicants && (
        <LinkButton variant="secondary" size="sm" to={`/my/jobs/${job.id}/applicants`}>
          지원자 관리
        </LinkButton>
      )}
      <RowMenu items={menuItems} />
    </>
  );
}

function hasJobActions(job: MyJob): boolean {
  const actions = myJobActions(job, todayKst());
  return actions.applicants || actions.edit || actions.delete || actions.cancel;
}

function MyJobRow({ job, onAction }: { job: MyJob; onAction: (pending: Pending) => void }) {
  return (
    <>
      <TableRow>
        <Td wrap>
          <Link href={`/jobs/${job.id}`}>{job.title}</Link>
        </Td>
        <Td>
          <JobStatus job={job} />
        </Td>
        <Td numeric>{`${job.firstWorkDate} ~ ${job.lastWorkDate}`}</Td>
        <Td align="end">{`${job.remainingHeadcount ?? 0} / ${job.headcount ?? 0}명`}</Td>
        <Td align="end">{formatWon(job.dailyWage ?? 0)}</Td>
        <Td numeric>{job.createdAt === undefined ? '-' : formatDate(job.createdAt)}</Td>
        <Td>
          <HStack gap={2} align="center">
            <JobActions job={job} onAction={onAction} />
          </HStack>
        </Td>
      </TableRow>
      {job.status === 'HIDDEN' && (
        <TableRow>
          <Td colSpan={7}>
            <HiddenJobNotice job={job} />
          </Td>
        </TableRow>
      )}
    </>
  );
}

function MyJobItem({ job, onAction }: { job: MyJob; onAction: (pending: Pending) => void }) {
  return (
    <MobileListItem
      title={
        <Link href={`/jobs/${job.id}`} color="primary" weight="bold">
          {job.title}
        </Link>
      }
      status={<JobStatus job={job} />}
      amount={`일당 ${formatWon(job.dailyWage ?? 0)}`}
      details={[
        `${job.firstWorkDate} ~ ${job.lastWorkDate}`,
        `남은 ${job.remainingHeadcount ?? 0} / ${job.headcount ?? 0}명`,
      ]}
      actions={hasJobActions(job) ? <JobActions job={job} onAction={onAction} /> : null}
    >
      {job.status === 'HIDDEN' && <HiddenJobNotice job={job} />}
    </MobileListItem>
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
  const close = () => setPending(null);
  return (
    <>
      <MyJobListView
        jobs={jobs}
        filtered={filtered}
        page={page}
        onPage={onPage}
        onAction={setPending}
      />
      {pending?.kind === 'delete' && <DeleteModal jobId={pending.jobId} onClose={close} />}
      {pending?.kind === 'cancel' && <CancelModal jobId={pending.jobId} onClose={close} />}
    </>
  );
}

function MyJobListView({
  jobs,
  filtered,
  page,
  onPage,
  onAction,
}: {
  jobs: ReturnType<typeof useMyJobs>;
  filtered: boolean;
  page: number;
  onPage: (page: number) => void;
  onAction: (pending: Pending) => void;
}) {
  const narrow = useMediaQuery('(max-width: 820px)');
  return (
    <QueryArea query={jobs} rows={4}>
      {(data) => {
        if (data.totalElements === 0 && filtered) {
          return <EmptyState message="조건에 맞는 공고가 없어요." />;
        }
        if (data.totalElements === 0) {
          return (
            <EmptyState
              message="등록한 공고가 없어요."
              link={{ to: '/jobs/new', label: '공고 등록하기' }}
            />
          );
        }
        return (
          <ListBusy busy={jobs.isPlaceholderData}>
            <VStack gap={4}>
              {narrow ? (
                <MobileList label="내 공고">
                  {data.content.map((job) => (
                    <MyJobItem key={job.id} job={job} onAction={onAction} />
                  ))}
                </MobileList>
              ) : (
                <Table columns={COLUMNS}>
                  {data.content.map((job) => (
                    <MyJobRow key={job.id} job={job} onAction={onAction} />
                  ))}
                </Table>
              )}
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
    <Page>
      <PageHeader title="내 공고" />
      <FilterChips
        label="상태"
        options={STATUS_OPTIONS}
        value={query.values.status ?? ''}
        onChange={(status) => setSearch(changeFilters(search, { status }))}
      />
      {request.kind === 'ready' && (
        <MyJobList
          params={Object.fromEntries(request.params)}
          filtered={query.values.status !== undefined}
          page={query.page}
          onPage={changePage}
        />
      )}
    </Page>
  );
}
