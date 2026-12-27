import { Fragment, useRef, useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  useBatchExecutions,
  useRunBatch,
  type BatchExecution,
} from '../../api/hooks/useAdminBatch';
import type { QueryValues } from '../../api/paths';
import { AdminList } from '../../components/AdminList';
import { AdminPage } from '../../components/AdminPage';
import { Button } from '../../components/Button';
import { FieldAction } from '../../components/Field';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { Modal } from '../../components/Modal';
import { StatusTag } from '../../components/StatusTag';
import { addDays, formatDateTime, todayKst } from '../../lib/date';
import { showsInForm } from '../../lib/errors';
import { BATCH_STATUS } from '../../lib/labels';
import { parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
import { useForm } from '../../lib/useForm';
import { required, targetDateRule, type Rules } from '../../lib/validation';

const SCHEMA: ListSchema<'/api/admin/batch/executions'> = { fields: {} };

type RunValues = { targetDate: string };

const RULES: Rules<RunValues> = { targetDate: [required, targetDateRule] };

type Step = BatchExecution['steps'][number];

function StepItem({ step }: { step: Step }) {
  const skipped = step.skipCount >= 1 ? ` 건너뜀 ${step.skipCount}` : '';
  return (
    <li data-status={step.status}>
      <b>
        {step.name.split(/(?<=_)/).map((part, index) => (
          <Fragment key={index}>
            {part}
            <wbr />
          </Fragment>
        ))}
      </b>
      <p>{`${BATCH_STATUS[step.status].label}, 읽기 ${step.readCount} 쓰기 ${step.writeCount}${skipped}`}</p>
    </li>
  );
}

function ExecutionItem({ execution }: { execution: BatchExecution }) {
  const endedAt = execution.endedAt == null ? '-' : formatDateTime(execution.endedAt);
  return (
    <li className="card">
      <header>
        <h2>
          {execution.targetDate} <StatusTag {...BATCH_STATUS[execution.status]} />
        </h2>
        <p className="sub">{`#${execution.id} ${formatDateTime(execution.startedAt)} ~ ${endedAt}`}</p>
      </header>
      <ol>
        {execution.steps.map((step) => (
          <StepItem key={step.name} step={step} />
        ))}
      </ol>
    </li>
  );
}

function ExecutionList({
  params,
  page,
}: {
  params: QueryValues<'/api/admin/batch/executions'>;
  page: number;
}) {
  return (
    <AdminList query={useBatchExecutions(params)} empty="실행 이력이 없어요." page={page}>
      {(executions) => (
        <ul className="batch-runs" aria-label="실행 이력">
          {executions.map((execution) => (
            <ExecutionItem key={execution.id} execution={execution} />
          ))}
        </ul>
      )}
    </AdminList>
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
    <form
      ref={element}
      className="admin-filter"
      aria-label="배치 실행"
      noValidate
      onSubmit={submit}
    >
      {form.formError !== null && <FormErrorBox message={form.formError} />}
      <fieldset className="admin-fields" aria-label="배치 실행 조건">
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
      </fieldset>
      {confirming && (
        <ConfirmModal
          targetDate={form.values.targetDate}
          pending={run.isPending}
          onConfirm={confirm}
          onClose={() => setConfirming(false)}
        />
      )}
    </form>
  );
}

export function AdminBatchPage() {
  const [search] = useSearchParams();
  const query = parseListQuery(search, SCHEMA);
  const request = toApiRequest(query, SCHEMA);

  return (
    <AdminPage title="배치">
      <RunForm />
      {request.kind === 'ready' && (
        <ExecutionList params={Object.fromEntries(request.params)} page={query.page} />
      )}
    </AdminPage>
  );
}
