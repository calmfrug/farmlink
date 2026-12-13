import { useRef, useState, type ReactNode } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  useAdminDispute,
  useResolveDispute,
  type DisputeDetail,
} from '../../api/hooks/useAdminDisputes';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { SkeletonRows } from '../../components/Skeleton';
import { LINK } from '../../components/styles';
import { StatusPage } from '../../components/StatusPage';
import { Table, Td } from '../../components/Table';
import { Textarea } from '../../components/Textarea';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { formatDate, formatDateTime, formatTime } from '../../lib/date';
import { errorView, showsInForm } from '../../lib/errors';
import { ATTENDANCE, CHECKIN_TYPE, DISPUTE_STATUS } from '../../lib/labels';
import { useForm } from '../../lib/useForm';
import { reasonRule } from '../../lib/validation';
import { ScheduleNotes } from '../my/ScheduleNotes';
import { isEntityId } from '../../lib/ids';

const LIST_PATH = '/admin/disputes';
const CARD = 'rounded-3xl bg-surface p-6';
const TIME_LENGTH = 5;
const SCHEDULE_COLUMNS = ['작업일', '출근', '기록'] as const;

type Action = 'accept' | 'dismiss';

const CONFIRM = {
  accept: {
    title: '이의를 인정할까요?',
    description: '근무가 출근으로 바뀌고 구인자에게 감점이 하나 붙습니다.',
    label: '인정',
  },
  dismiss: {
    title: '이의를 기각할까요?',
    description: '노쇼가 확정되고 작업자에게 감점이 하나 더 붙습니다.',
    label: '기각',
  },
} as const;

function Fields({ items }: { items: readonly (readonly [label: string, value: ReactNode])[] }) {
  return (
    <dl className="mt-4 grid grid-cols-1 gap-x-6 gap-y-3 sm:grid-cols-2">
      {items.map(([label, value]) => (
        <div key={label} className="flex flex-col gap-1">
          <dt className="text-xs font-medium text-text-muted">{label}</dt>
          <dd className="text-sm text-text">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

function MemberLink({ member }: { member: { id: number; name: string } }) {
  return (
    <Link to={`/admin/members/${member.id}`} className={LINK}>
      {member.name}
    </Link>
  );
}

function Summary({ dispute }: { dispute: DisputeDetail }) {
  return (
    <section aria-label="이의 내용" className={CARD}>
      <Fields
        items={[
          [
            '공고',
            <Link key="job" to={`/admin/jobs/${dispute.job.id}`} className={LINK}>
              {dispute.job.title}
            </Link>,
          ],
          ['작업일', formatDate(dispute.workDate)],
          ['작업자', <MemberLink key="worker" member={dispute.worker} />],
          ['구인자', <MemberLink key="poster" member={dispute.poster} />],
          ['근무 시작', dispute.startTime.slice(0, TIME_LENGTH)],
          [
            '작업자 출근 신고',
            `${formatTime(dispute.checkinAt)} (${CHECKIN_TYPE[dispute.checkinType]})`,
          ],
          ['구인자 노쇼 처리', formatDateTime(dispute.noShowAt)],
          ['이의 제기', formatDateTime(dispute.createdAt)],
          ['이의 사유', dispute.reason],
        ]}
      />
    </section>
  );
}

function Schedules({ dispute }: { dispute: DisputeDetail }) {
  return (
    <section aria-label="이 지원의 근무" className={`${CARD} flex flex-col gap-4`}>
      <h2 className="text-lg font-bold tracking-tight text-text">이 지원의 근무</h2>
      <Table columns={SCHEDULE_COLUMNS}>
        {dispute.schedules.map((schedule) => (
          <tr key={schedule.id}>
            <Td>{formatDate(schedule.workDate)}</Td>
            <Td>
              <Badge {...ATTENDANCE[schedule.attendance]} />
            </Td>
            <Td>
              <span className="flex flex-wrap items-center gap-2">
                <ScheduleNotes schedule={schedule} />
              </span>
            </Td>
          </tr>
        ))}
      </Table>
    </section>
  );
}

function Result({ dispute }: { dispute: DisputeDetail }) {
  return (
    <section aria-label="처리 결과" className={CARD}>
      <Fields
        items={[
          ['처리 사유', dispute.adminComment ?? '-'],
          ['처리자', dispute.admin?.name ?? '-'],
          ['처리일', dispute.processedAt == null ? '-' : formatDate(dispute.processedAt)],
        ]}
      />
    </section>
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
    <form
      ref={formRef}
      aria-label="처리"
      noValidate
      onSubmit={(event) => event.preventDefault()}
      className={`${CARD} flex flex-col gap-4`}
    >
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
      <div className="flex justify-end gap-2">
        <Button variant="secondary" disabled={pending} onClick={() => ask('dismiss')}>
          기각
        </Button>
        <Button disabled={pending} onClick={() => ask('accept')}>
          인정
        </Button>
      </div>
      {confirming !== null && (
        <GlassModal
          title={CONFIRM[confirming].title}
          description={CONFIRM[confirming].description}
          closeDisabled={pending}
          onClose={() => setConfirming(null)}
          actions={
            <Button
              pending={pending}
              variant="danger"
              className="flex-1"
              disabled={pending}
              onClick={() => confirm(confirming)}
            >
              {CONFIRM[confirming].label}
            </Button>
          }
        />
      )}
    </form>
  );
}

function DisputeView({ dispute }: { dispute: DisputeDetail }) {
  return (
    <>
      <Link to={LIST_PATH} className={`self-start ${LINK}`}>
        목록으로
      </Link>
      <div className="flex items-center gap-3">
        <h1 className="text-2xl font-bold tracking-tight text-text">출근 이의 #{dispute.id}</h1>
        <Badge {...DISPUTE_STATUS[dispute.status]} />
      </div>
      <Summary dispute={dispute} />
      <Schedules dispute={dispute} />
      {dispute.status === 'RECEIVED' ? (
        <ProcessForm dispute={dispute} />
      ) : (
        <Result dispute={dispute} />
      )}
    </>
  );
}

function DisputeNotFound() {
  return (
    <StatusPage
      title="요청하신 내용을 찾을 수 없습니다."
      link={{ to: LIST_PATH, label: '목록으로' }}
    />
  );
}

function DisputeContent({ id }: { id: number }) {
  const dispute = useAdminDispute(id);
  if (dispute.isPending) {
    return <SkeletonRows rows={5} />;
  }
  if (dispute.isError && errorView(dispute.error, 'query').display === 'notFound') {
    return <DisputeNotFound />;
  }
  if (dispute.isError && dispute.data === undefined) {
    return <AreaError error={dispute.error} onRetry={() => void dispute.refetch()} />;
  }
  return <DisputeView dispute={dispute.data} />;
}

export function DisputeDetailPage() {
  const { id } = useParams();
  return (
    <div className="flex flex-col gap-6 pb-10 pt-10">
      {id !== undefined && isEntityId(id) ? (
        <DisputeContent id={Number(id)} />
      ) : (
        <DisputeNotFound />
      )}
    </div>
  );
}
