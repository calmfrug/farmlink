import { useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  useAdminDispute,
  useResolveDispute,
  type DisputeDetail,
} from '../../api/hooks/useAdminDisputes';
import { AdminPage } from '../../components/AdminPage';
import { Actions } from '../../components/AskBox';
import { Button } from '../../components/Button';
import { Card } from '../../components/Card';
import { Columns } from '../../components/Columns';
import { DataTable } from '../../components/DataTable';
import { FactList } from '../../components/FactList';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Lines } from '../../components/Lines';
import { Modal } from '../../components/Modal';
import { QueryArea } from '../../components/QueryArea';
import { StatusPage } from '../../components/StatusPage';
import { StatusTag } from '../../components/StatusTag';
import { Textarea } from '../../components/Textarea';
import { formatDate, formatDateTime } from '../../lib/date';
import { showsInForm } from '../../lib/errors';
import { isEntityId } from '../../lib/ids';
import { ATTENDANCE, CHECKIN_TYPE, DISPUTE_STATUS } from '../../lib/labels';
import { useForm } from '../../lib/useForm';
import { reasonRule } from '../../lib/validation';
import { ScheduleNotes } from '../my/ScheduleNotes';

const LIST_PATH = '/admin/disputes';
const TIME_LENGTH = 5;
const SCHEDULE_COLUMNS = ['작업일', '출근', { label: '기록', kind: 'text' }] as const;

type Action = 'accept' | 'dismiss';

const CONFIRM = {
  accept: {
    title: '이의를 인정할까요?',
    description: '근무가 출근으로 바뀌고 구인자에게 감점이 하나 붙어요.',
    label: '인정',
  },
  dismiss: {
    title: '이의를 기각할까요?',
    description: '노쇼가 확정되고 작업자에게 감점이 하나 더 붙어요.',
    label: '기각',
  },
} as const;

function MemberLink({ member }: { member: { id: number; name: string } }) {
  return <Link to={`/admin/members/${member.id}`}>{member.name}</Link>;
}

function eventsOf(dispute: DisputeDetail) {
  return [
    {
      at: `${dispute.workDate} ${dispute.startTime.slice(0, TIME_LENGTH)}`,
      label: '근무 시작',
      note: null,
    },
    {
      at: formatDateTime(dispute.checkinAt),
      label: '작업자 출근 신고',
      note: CHECKIN_TYPE[dispute.checkinType],
    },
    { at: formatDateTime(dispute.noShowAt), label: '구인자 노쇼 처리', note: null },
    {
      at: formatDateTime(dispute.createdAt),
      label: '작업자 이의 제기',
      note: <Lines text={dispute.reason} />,
    },
  ].toSorted((a, b) => a.at.localeCompare(b.at));
}

function Summary({ dispute }: { dispute: DisputeDetail }) {
  return (
    <Card label="이의 내용">
      <h2>
        <Link to={`/admin/jobs/${dispute.job.id}`}>{dispute.job.title}</Link>
      </h2>
      <p className="row-note sub">
        <span>{`작업일 ${dispute.workDate}`}</span>
        <span>
          작업자 <MemberLink member={dispute.worker} />
        </span>
        <span>
          구인자 <MemberLink member={dispute.poster} />
        </span>
      </p>
      <ol className="timeline" aria-label="기록">
        {eventsOf(dispute).map(({ at, label, note }) => (
          <li key={label}>
            <time>{at}</time>
            <b>{label}</b>
            {note !== null && <blockquote>{note}</blockquote>}
          </li>
        ))}
      </ol>
    </Card>
  );
}

function Schedules({ dispute }: { dispute: DisputeDetail }) {
  return (
    <section aria-label="이 지원의 근무">
      <DataTable
        caption="이 지원의 근무"
        columns={SCHEDULE_COLUMNS}
        rows={dispute.schedules.map((schedule) => ({
          key: schedule.id,
          cells: [
            formatDate(schedule.workDate),
            <StatusTag {...ATTENDANCE[schedule.attendance]} />,
            <ScheduleNotes schedule={schedule} />,
          ],
        }))}
      />
    </section>
  );
}

function Result({ dispute }: { dispute: DisputeDetail }) {
  return (
    <Card title="처리 결과">
      <FactList
        items={[
          ['처리 사유', <Lines text={dispute.adminComment ?? '-'} />],
          ['처리자', dispute.admin?.name ?? '-'],
          ['처리일', dispute.processedAt == null ? '-' : formatDate(dispute.processedAt)],
        ]}
      />
    </Card>
  );
}

function ProcessForm({ dispute }: { dispute: DisputeDetail }) {
  const form = useForm({ comment: '' }, { comment: [reasonRule] });
  const formRef = useRef<HTMLFormElement>(null);
  const resolve = useResolveDispute(dispute.id);
  const [confirming, setConfirming] = useState<Action | null>(null);
  const pending = resolve.accept.isPending || resolve.dismiss.isPending;

  function ask(action: Action): void {
    if (formRef.current !== null && form.validateForSubmit(formRef.current)) {
      setConfirming(action);
    }
  }

  function showFailure(error: unknown): void {
    if (formRef.current !== null && showsInForm(error)) {
      form.showError(error, formRef.current);
    }
  }

  function confirm(action: Action): void {
    resolve[action].mutate(form.values.comment, {
      onError: showFailure,
      onSettled: () => setConfirming(null),
    });
  }

  return (
    <Card title="판정">
      <form
        ref={formRef}
        className="judge"
        aria-label="처리"
        noValidate
        onSubmit={(event) => event.preventDefault()}
      >
        <FactList
          layout="stacked"
          items={[
            ['인정하면', CONFIRM.accept.description],
            ['기각하면', CONFIRM.dismiss.description],
          ]}
        />
        {form.formError !== null && <FormErrorBox message={form.formError} />}
        <Textarea
          label="처리 사유"
          name="comment"
          value={form.values.comment}
          disabled={pending}
          onChange={(event) => form.change('comment', event.target.value)}
          onBlur={() => form.blur('comment')}
          error={form.errors.comment}
        />
        <Actions>
          <Button variant="secondary" disabled={pending} onClick={() => ask('dismiss')}>
            기각
          </Button>
          <Button disabled={pending} onClick={() => ask('accept')}>
            인정
          </Button>
        </Actions>
        {confirming !== null && (
          <Modal
            title={CONFIRM[confirming].title}
            description={CONFIRM[confirming].description}
            closeDisabled={pending}
            onClose={() => setConfirming(null)}
            action={{
              label: CONFIRM[confirming].label,
              destructive: true,
              pending,
              onAction: () => confirm(confirming),
            }}
          />
        )}
      </form>
    </Card>
  );
}

function DisputeView({ dispute }: { dispute: DisputeDetail }) {
  return (
    <AdminPage
      backTo={LIST_PATH}
      title={`출근 이의 #${dispute.id}`}
      badge={<StatusTag {...DISPUTE_STATUS[dispute.status]} />}
    >
      <Columns
        side={
          dispute.status === 'RECEIVED' ? (
            <ProcessForm dispute={dispute} />
          ) : (
            <Result dispute={dispute} />
          )
        }
      >
        <Summary dispute={dispute} />
        <Schedules dispute={dispute} />
      </Columns>
    </AdminPage>
  );
}

function DisputeNotFound() {
  return (
    <StatusPage title="요청한 내용을 찾을 수 없어요" link={{ to: LIST_PATH, label: '목록으로' }} />
  );
}

function DisputeContent({ id }: { id: number }) {
  const dispute = useAdminDispute(id);
  return (
    <QueryArea query={dispute} rows={5} notFound={<DisputeNotFound />}>
      {(data) => <DisputeView dispute={data} />}
    </QueryArea>
  );
}

export function DisputeDetailPage() {
  const { id } = useParams();
  return id !== undefined && isEntityId(id) ? (
    <DisputeContent id={Number(id)} />
  ) : (
    <DisputeNotFound />
  );
}
