import { useRef, useState, type FormEvent } from 'react';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { List, ListItem } from '@astryxdesign/core/List';
import { useSearchParams } from 'react-router-dom';
import {
  useBatchExecutions,
  useRunBatch,
  type BatchExecution,
} from '../../api/hooks/useAdminBatch';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { FieldAction } from '../../components/Field';
import { EmptyState } from '../../components/EmptyState';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { addDays, formatDateTime, todayKst } from '../../lib/date';
import { showsInForm } from '../../lib/errors';
import { BATCH_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { useForm } from '../../lib/useForm';
import { required, targetDateRule, type Rules } from '../../lib/validation';

const SCHEMA: ListSchema = { fields: {} };
const COLUMNS = ['ID', '기준일', '상태', '시작', '종료', '단계'] as const;

type RunValues = { targetDate: string };

const RULES: Rules<RunValues> = { targetDate: [required, targetDateRule] };

function ExecutionRow({ execution }: { execution: BatchExecution }) {
  return (
    <TableRow>
      <Td>{execution.id}</Td>
      <Td>{execution.targetDate}</Td>
      <Td>
        <Badge {...BATCH_STATUS[execution.status]} />
      </Td>
      <Td>{formatDateTime(execution.startedAt)}</Td>
      <Td>{execution.endedAt == null ? '-' : formatDateTime(execution.endedAt)}</Td>
      <Td>
        <List density="compact">
          {execution.steps.map((step) => (
            <ListItem
              key={step.name}
              label={
                <>
                  {step.name} <Badge {...BATCH_STATUS[step.status]} />
                  {` 읽기 ${step.readCount} 쓰기 ${step.writeCount}`}
                  {step.skipCount >= 1 && ` 건너뜀 ${step.skipCount}`}
                </>
              }
            />
          ))}
        </List>
      </Td>
    </TableRow>
  );
}

function ExecutionList({
  params,
  page,
  onPage,
}: {
  params: Readonly<Record<string, string>>;
  page: number;
  onPage: (page: number) => void;
}) {
  const executions = useBatchExecutions(params);
  if (executions.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (executions.isError) {
    return <AreaError error={executions.error} onRetry={() => void executions.refetch()} />;
  }
  if (executions.data.totalElements === 0) {
    return <EmptyState message="실행 이력이 없어요." />;
  }
  return (
    <ListBusy busy={executions.isPlaceholderData}>
      <VStack gap={4}>
        <Table columns={COLUMNS}>
          {executions.data.content.map((execution) => (
            <ExecutionRow key={execution.id} execution={execution} />
          ))}
        </Table>
        <HStack justify="center">
          <Pagination page={page} totalPages={executions.data.totalPages} onChange={onPage} />
        </HStack>
      </VStack>
    </ListBusy>
  );
}

function ConfirmModal({
  targetDate,
  pending,
  onConfirm,
  onClose,
}: {
  targetDate: string;
  pending: boolean;
  onConfirm: () => void;
  onClose: () => void;
}) {
  return (
    <Modal
      title="배치를 실행할까요?"
      description={`${targetDate} 기준으로 일 배치를 실행해요.`}
      cancelLabel="닫기"
      closeDisabled={pending}
      onClose={onClose}
      action={{ label: '실행', pending, onAction: onConfirm }}
    />
  );
}

function RunForm() {
  const form = useForm<RunValues>({ targetDate: addDays(todayKst(), -1) }, RULES);
  const run = useRunBatch();
  const element = useRef<HTMLFormElement>(null);
  const [confirming, setConfirming] = useState(false);

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    if (form.validateForSubmit(event.currentTarget)) {
      setConfirming(true);
    }
  }

  function confirm(): void {
    run.mutate(
      { targetDate: form.values.targetDate },
      {
        onSettled: () => setConfirming(false),
        onError: (error) => {
          if (element.current !== null && showsInForm(error)) {
            form.showError(error, element.current);
          }
        },
      },
    );
  }

  return (
    <form ref={element} aria-label="배치 실행" noValidate onSubmit={submit}>
      <PagePanel label="배치 실행 조건">
        <VStack gap={3}>
          {form.formError !== null && <FormErrorBox message={form.formError} />}
          <HStack gap={3} align="start" wrap="wrap">
            <Input
              label="기준일"
              name="targetDate"
              type="date"
              size="medium"
              value={form.values.targetDate}
              onChange={(event) => form.change('targetDate', event.target.value)}
              error={form.errors.targetDate}
            />
            <FieldAction>
              <Button type="submit">실행</Button>
            </FieldAction>
          </HStack>
          {confirming && (
            <ConfirmModal
              targetDate={form.values.targetDate}
              pending={run.isPending}
              onConfirm={confirm}
              onClose={() => setConfirming(false)}
            />
          )}
        </VStack>
      </PagePanel>
    </form>
  );
}

export function AdminBatchPage() {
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
      <PageHeader title="배치" />
      <RunForm />
      {request.kind === 'ready' && (
        <ExecutionList
          params={Object.fromEntries(request.params)}
          page={query.page}
          onPage={changePage}
        />
      )}
    </Page>
  );
}
