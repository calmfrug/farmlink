import { Fragment, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useApplication, useMarkAttendance, useSchedules } from '../../api/hooks/useMyApplications';
import type { ApplicationView, ScheduleView } from '../../api/hooks/useMyApplications';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { Forbidden } from '../../components/Forbidden';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { LINK, PAGE } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { Modal } from '../../components/Modal';
import { errorView } from '../../lib/errors';
import { formatTime } from '../../lib/date';
import { formatRating } from '../../lib/format';
import { APPLICATION_STATUS, ATTENDANCE, gradeBadge } from '../../lib/labels';
import { attendanceActions } from './attendanceActions';
import { ScheduleNotes } from './ScheduleNotes';
import { isEntityId } from '../../lib/ids';

const COLUMNS = ['작업일', '결과', '처리'] as const;

const NOTICE = '처리하지 않은 근무는 마지막 작업일 3일 뒤 자동으로 출근 처리돼요.';
const DISPUTE_NOTICE =
  '출근을 신고한 날을 노쇼로 처리하면 작업자가 이의를 제기할 수 있고 관리자가 판정해요.';
const CODE_NOTICE = '작업자가 출근 신고할 때 넣도록 이 코드를 보여 주세요.';
const AFTER_NO_SHOW_NOTICE =
  '작업자가 이의를 제기할 수 있는 근무가 있어 이의 기한(마지막 작업일 3일 뒤)이 지나면 정산이 만들어져요.';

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
        <>
          <span className="block">{`${schedule.workDate} 근무를 노쇼로 처리해요. 구인자는 노쇼를 되돌릴 수 없고 작업자의 노쇼 횟수에 들어가요.`}</span>
          {schedule.checkinAt != null && (
            <span className="mt-2 block">
              {`작업자가 ${formatTime(schedule.checkinAt)}에 출근을 신고했어요. 노쇼로 처리하면 작업자가 이의를 제기할 수 있고, 이의가 인정되면 구인자 감점이 하나 붙어요.`}
            </span>
          )}
        </>
      }
      closeDisabled={pending}
      onClose={onClose}
      actions={
        <Button
          pending={pending}
          variant="danger"
          className="flex-1"
          disabled={pending}
          onClick={onConfirm}
        >
          노쇼로 처리
        </Button>
      }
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
    <section aria-label="지원 요약" className="flex flex-wrap items-center gap-4">
      <span className="text-xl font-bold tracking-tight text-text">{applicant.name}</span>
      <Badge {...gradeBadge(applicant.gradeCode)} />
      <span className="text-text-sub">{`★${formatRating(applicant.avgRating)}`}</span>
      <span className="text-base text-text">{application.job.title}</span>
      <Badge {...APPLICATION_STATUS[application.status]} />
    </section>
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
  if (schedules.isPending) {
    return <SkeletonRows rows={3} />;
  }
  if (schedules.isError) {
    return <AreaError error={schedules.error} onRetry={() => void schedules.refetch()} />;
  }
  return (
    <>
      <Table columns={COLUMNS}>
        {schedules.data.map((schedule) => {
          const actions = attendanceActions(
            application.status,
            application.job.lastWorkDate,
            schedule,
            now,
          );
          return (
            <Fragment key={schedule.id}>
              <tr>
                <Td>{schedule.workDate}</Td>
                <Td>
                  <Badge {...ATTENDANCE[schedule.attendance]} />
                </Td>
                <Td>
                  <div className="flex flex-wrap items-center gap-2">
                    <ScheduleNotes schedule={schedule} hideReceived />
                    {schedule.attendance === 'DISPUTED' && (
                      <span className="text-text-sub">관리자 확인 중</span>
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
                  </div>
                </Td>
              </tr>
              {schedule.checkinCode != null && (
                <tr>
                  <Td colSpan={COLUMNS.length}>
                    <div className="flex flex-wrap items-center gap-3">
                      <span className="font-semibold tabular-nums">{`현장 확인 코드 ${schedule.checkinCode}`}</span>
                      <span className="text-text-sub">{CODE_NOTICE}</span>
                    </div>
                  </Td>
                </tr>
              )}
            </Fragment>
          );
        })}
      </Table>
      <div className="flex flex-col gap-1 text-sm text-text-sub">
        <p>{NOTICE}</p>
        <p>{DISPUTE_NOTICE}</p>
      </div>
      {mark.data?.applicationStatus === 'ACCEPTED' &&
        schedules.data.every((schedule) => schedule.attendance !== 'PENDING') && (
          <p className="text-sm text-text-sub">{AFTER_NO_SHOW_NOTICE}</p>
        )}
      {mark.data?.settlementId != null && (
        <Link to="/my/settlements?as=POSTER" className={LINK}>
          정산 보기
        </Link>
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
}

function AttendanceContent({ id }: { id: number }) {
  const application = useApplication(id);
  if (application.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (application.isError) {
    const { display } = errorView(application.error, 'query');
    if (display === 'notFound') {
      return <ApplicationNotFound />;
    }
    if (display === 'forbidden') {
      return <Forbidden home="user" />;
    }
    return <AreaError error={application.error} onRetry={() => void application.refetch()} />;
  }
  const { applicant } = application.data;
  if (applicant === null) {
    return <Forbidden home="user" />;
  }
  return (
    <>
      <Link to={`/my/jobs/${application.data.job.id}/applicants`} className={LINK}>
        &lt; 지원자 관리
      </Link>
      <Summary application={application.data} applicant={applicant} />
      <Attendance application={application.data} />
    </>
  );
}

export function AttendancePage() {
  const { id } = useParams();
  return (
    <div className={PAGE}>
      {id !== undefined && isEntityId(id) ? (
        <AttendanceContent id={Number(id)} />
      ) : (
        <ApplicationNotFound />
      )}
    </div>
  );
}
