import { Card } from '@astryxdesign/core/Card';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { TableRow } from '@astryxdesign/core/Table';
import { Heading } from '@astryxdesign/core/Text';
import { useRef, useState } from 'react';
import { useParams } from 'react-router-dom';
import { Fields, Panel } from './Panel';
import {
  useAdminDispute,
  useResolveDispute,
  type DisputeDetail,
} from '../../api/hooks/useAdminDisputes';
import { AreaError } from '../../components/AreaError';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { FormErrorBox } from '../../components/FormErrorBox';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { Table, Td } from '../../components/Table';
import { Textarea } from '../../components/Textarea';
import { Modal } from '../../components/Modal';
import { formatDate, formatDateTime, formatTime } from '../../lib/date';
import { errorView, showsInForm } from '../../lib/errors';
import { ATTENDANCE, CHECKIN_TYPE, DISPUTE_STATUS } from '../../lib/labels';
import { useForm } from '../../lib/useForm';
import { reasonRule } from '../../lib/validation';
import { ScheduleNotes } from '../my/ScheduleNotes';
import { isEntityId } from '../../lib/ids';

const LIST_PATH = '/admin/disputes';
const TIME_LENGTH = 5;
const SCHEDULE_COLUMNS = ['작업일', '출근', '기록'] as const;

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
  return <Link href={`/admin/members/${member.id}`}>{member.name}</Link>;
}

function Summary({ dispute }: { dispute: DisputeDetail }) {
  return (
    <Panel label="이의 내용">
      <Fields
        items={[
          [
            '공고',
            <Link key="job" href={`/admin/jobs/${dispute.job.id}`}>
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
    </Panel>
  );
}

function Schedules({ dispute }: { dispute: DisputeDetail }) {
  return (
    <Panel label="이 지원의 근무">
      <Heading level={3}>이 지원의 근무</Heading>
      <Table columns={SCHEDULE_COLUMNS}>
        {dispute.schedules.map((schedule) => (
          <TableRow key={schedule.id}>
            <Td>{formatDate(schedule.workDate)}</Td>
            <Td>
              <Badge {...ATTENDANCE[schedule.attendance]} />
            </Td>
            <Td wrap>
              <HStack gap={2} align="center" wrap="wrap">
                <ScheduleNotes schedule={schedule} />
              </HStack>
            </Td>
          </TableRow>
        ))}
      </Table>
    </Panel>
  );
}

function Result({ dispute }: { dispute: DisputeDetail }) {
  return (
    <Panel label="처리 결과">
      <Fields
        items={[
          ['처리 사유', dispute.adminComment ?? '-'],
          ['처리자', dispute.admin?.name ?? '-'],
          ['처리일', dispute.processedAt == null ? '-' : formatDate(dispute.processedAt)],
        ]}
      />
    </Panel>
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
    <form ref={formRef} aria-label="처리" noValidate onSubmit={(event) => event.preventDefault()}>
      <Card>
        <VStack gap={4}>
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
          <HStack gap={2} justify="end">
            <Button variant="secondary" disabled={pending} onClick={() => ask('dismiss')}>
              기각
            </Button>
            <Button disabled={pending} onClick={() => ask('accept')}>
              인정
            </Button>
          </HStack>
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
        </VStack>
      </Card>
    </form>
  );
}

function DisputeView({ dispute }: { dispute: DisputeDetail }) {
  return (
    <>
      <HStack>
        <Link href={LIST_PATH}>목록으로</Link>
      </HStack>
      <PageHeader
        title={`출근 이의 #${dispute.id}`}
        badge={<Badge {...DISPUTE_STATUS[dispute.status]} />}
      />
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
    <StatusPage title="요청한 내용을 찾을 수 없어요" link={{ to: LIST_PATH, label: '목록으로' }} />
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
    <Page>
      {id !== undefined && isEntityId(id) ? (
        <DisputeContent id={Number(id)} />
      ) : (
        <DisputeNotFound />
      )}
    </Page>
  );
}
