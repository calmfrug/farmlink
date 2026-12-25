import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { Section } from '@astryxdesign/core/Section';
import { TableRow } from '@astryxdesign/core/Table';
import { Text } from '@astryxdesign/core/Text';
import { Fragment, useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { useApplication, useMarkAttendance, useSchedules } from '../../api/hooks/useMyApplications';
import type { ApplicationView, ScheduleView } from '../../api/hooks/useMyApplications';
import { QueryArea } from '../../components/QueryArea';
import { Badge } from '../../components/Badge';
import { GradeToken } from '../../components/GradeToken';
import { Button } from '../../components/Button';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Forbidden } from '../../components/Forbidden';
import { StatusPage } from '../../components/StatusPage';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { formatTime } from '../../lib/date';
import { formatRating } from '../../lib/format';
import { APPLICATION_STATUS, ATTENDANCE } from '../../lib/labels';
import { attendanceActions } from './attendanceActions';
import { ScheduleNotes } from './ScheduleNotes';
import { isEntityId } from '../../lib/ids';

const COLUMNS = ['작업일', '결과', '처리'] as const;

const NOTICE = '처리하지 않은 근무는 마지막 작업일 3일 뒤 자동으로 출근 처리돼요.';
const DISPUTE_NOTICE = '출근을 신고한 날을 노쇼로 처리하면 작업자가 이의를 제기할 수 있어요.';
const CODE_NOTICE = '작업자가 출근을 신고할 때 입력하는 코드예요.';
const AFTER_NO_SHOW_NOTICE =
  '이의 기한(노쇼로 처리한 날 3일 뒤)과 마지막 작업일 3일 뒤가 모두 지나면 정산이 만들어져요.';

function noShowNotice(schedule: ScheduleView): string {
  return `${schedule.workDate} 근무를 노쇼로 처리해요. 처리한 노쇼는 되돌릴 수 없고 작업자의 노쇼 횟수에 들어가요.`;
}

type Applicant = NonNullable<ApplicationView['applicant']>;

function ApplicationNotFound() {
  return (
    <StatusPage title="지원을 찾을 수 없어요." link={{ to: '/my/jobs', label: '내 공고로' }} />
  );
}

function NoShowModal({
  schedule,
  pending,
  onConfirm,
  onClose,
}: {
  schedule: ScheduleView;
  pending: boolean;
  onConfirm: () => void;
  onClose: () => void;
}) {
  return (
    <Modal
      title="노쇼로 처리할까요?"
      description={
        schedule.checkinAt == null
          ? noShowNotice(schedule)
          : `${noShowNotice(schedule)} 작업자가 ${formatTime(schedule.checkinAt)}에 출근을 신고했어요. 작업자가 이의를 제기해 인정되면 구인자 감점이 하나 붙어요.`
      }
      closeDisabled={pending}
      onClose={onClose}
      action={{ label: '노쇼로 처리', destructive: true, pending, onAction: onConfirm }}
    />
  );
}

function Summary({
  application,
  applicant,
}: {
  application: ApplicationView;
  applicant: Applicant;
}) {
  return (
    <Section role="region" aria-label="지원 요약" variant="transparent" padding={0}>
      <HStack gap={4} wrap="wrap" align="center">
        <Text type="large" weight="bold">
          {applicant.name}
        </Text>
        <GradeToken code={applicant.gradeCode} />
        <Text color="secondary">{`★${formatRating(applicant.avgRating)}`}</Text>
        <Text>{application.job.title}</Text>
        <Badge {...APPLICATION_STATUS[application.status]} />
      </HStack>
    </Section>
  );
}

const TICK_MS = 60_000;

function useNow(): Date {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const timer = setInterval(() => setNow(new Date()), TICK_MS);
    return () => clearInterval(timer);
  }, []);
  return now;
}

function Attendance({ application }: { application: ApplicationView }) {
  const schedules = useSchedules(application.id, true);
  const mark = useMarkAttendance(application.id);
  const [confirming, setConfirming] = useState<ScheduleView | null>(null);
  const now = useNow();
  return (
    <QueryArea query={schedules} rows={3}>
      {(data) => {
        return (
          <>
            <Table columns={COLUMNS}>
              {data.map((schedule) => {
                const actions = attendanceActions(
                  application.status,
                  application.job.lastWorkDate,
                  schedule,
                  now,
                );
                return (
                  <Fragment key={schedule.id}>
                    <TableRow>
                      <Td numeric>{schedule.workDate}</Td>
                      <Td>
                        <Badge {...ATTENDANCE[schedule.attendance]} />
                      </Td>
                      <Td wrap>
                        <HStack gap={2} align="center" wrap="wrap">
                          <ScheduleNotes schedule={schedule} hideReceived />
                          {schedule.attendance === 'DISPUTED' && (
                            <Text color="secondary">관리자 확인 중</Text>
                          )}
                          {actions.attend === 'beforeWorkDate' && (
                            <Button variant="secondary" size="sm" disabled>
                              작업일 전
                            </Button>
                          )}
                          {actions.attend === 'enabled' && (
                            <Button
                              variant="secondary"
                              size="sm"
                              disabled={mark.isPending}
                              onClick={() =>
                                mark.mutate({ scheduleId: schedule.id, attendance: 'ATTENDED' })
                              }
                            >
                              출근
                            </Button>
                          )}
                          {actions.noShow === 'enabled' && (
                            <Button
                              variant="outline"
                              size="sm"
                              disabled={mark.isPending}
                              onClick={() => setConfirming(schedule)}
                            >
                              노쇼
                            </Button>
                          )}
                          {typeof actions.noShow === 'object' && (
                            <Button variant="outline" size="sm" disabled>
                              {`${actions.noShow.waitsUntil}부터 노쇼 처리`}
                            </Button>
                          )}
                        </HStack>
                      </Td>
                    </TableRow>
                    {schedule.checkinCode != null && (
                      <TableRow>
                        <Td colSpan={COLUMNS.length}>
                          <HStack gap={3} wrap="wrap" align="center">
                            <Text weight="semibold">{`현장 확인 코드 ${schedule.checkinCode}`}</Text>
                            <Text color="secondary">{CODE_NOTICE}</Text>
                          </HStack>
                        </Td>
                      </TableRow>
                    )}
                  </Fragment>
                );
              })}
            </Table>
            <VStack gap={1}>
              <Text as="p" type="body" size="sm" color="secondary">
                {NOTICE}
              </Text>
              <Text as="p" type="body" size="sm" color="secondary">
                {DISPUTE_NOTICE}
              </Text>
            </VStack>
            {mark.data?.applicationStatus === 'ACCEPTED' &&
              data.every((schedule) => schedule.attendance !== 'PENDING') && (
                <Text as="p" type="body" size="sm" color="secondary">
                  {AFTER_NO_SHOW_NOTICE}
                </Text>
              )}
            {mark.data?.settlementId != null && (
              <Link href="/my/settlements?as=POSTER">정산 보기</Link>
            )}
            {confirming !== null && (
              <NoShowModal
                schedule={confirming}
                pending={mark.isPending}
                onConfirm={() =>
                  mark.mutate(
                    { scheduleId: confirming.id, attendance: 'NO_SHOW' },
                    { onSettled: () => setConfirming(null) },
                  )
                }
                onClose={() => setConfirming(null)}
              />
            )}
          </>
        );
      }}
    </QueryArea>
  );
}

function AttendanceContent({ id }: { id: number }) {
  const application = useApplication(id);
  return (
    <QueryArea
      query={application}
      rows={4}
      notFound={<ApplicationNotFound />}
      forbidden={<Forbidden home="user" />}
    >
      {(data) => {
        const { applicant } = data;
        if (applicant === null) {
          return <Forbidden home="user" />;
        }
        return (
          <>
            <Link href={`/my/jobs/${data.job.id}/applicants`}>&lt; 지원자 관리</Link>
            <PageHeader title="출근 체크" />
            <Summary application={data} applicant={applicant} />
            <Attendance application={data} />
          </>
        );
      }}
    </QueryArea>
  );
}

export function AttendancePage() {
  const { id } = useParams();
  return (
    <Page>
      {id !== undefined && isEntityId(id) ? (
        <AttendanceContent id={Number(id)} />
      ) : (
        <ApplicationNotFound />
      )}
    </Page>
  );
}
