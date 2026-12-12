import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useApplication, useMarkAttendance, useSchedules } from '../../api/hooks/useMyApplications';
import type { ApplicationView, ScheduleView } from '../../api/hooks/useMyApplications';
import { AreaError } from '../../components/AreaError';
import { Badge } from '../../components/Badge';
import { Button } from '../../components/Button';
import { Forbidden } from '../../components/Forbidden';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { LINK } from '../../components/styles';
import { Table, Td } from '../../components/Table';
import { GlassModal } from '../../components/ui/glass/GlassModal';
import { errorView } from '../../lib/errors';
import { formatRating } from '../../lib/format';
import { APPLICATION_STATUS, ATTENDANCE, gradeBadge } from '../../lib/labels';
import { JOB_ID } from '../jobs/JobNotFound';
import { attendanceActions } from './attendanceActions';

const COLUMNS = ['작업일', '결과', '처리'] as const;

const NOTICE = '처리하지 않은 근무는 마지막 작업일 3일 뒤 자동으로 출근 처리됩니다.';

type Applicant = NonNullable<ApplicationView['applicant']>;

function ApplicationNotFound() {
  return (
    <StatusPage title="지원을 찾을 수 없습니다." link={{ to: '/my/jobs', label: '내 공고로' }} />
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
    <GlassModal
      title="노쇼로 처리할까요?"
      description={`${schedule.workDate} 근무를 노쇼로 처리합니다. 구인자는 노쇼를 되돌릴 수 없고 작업자의 노쇼 횟수에 들어갑니다.`}
      closeDisabled={pending}
      onClose={onClose}
      actions={
        <Button variant="danger" className="flex-1" disabled={pending} onClick={onConfirm}>
          {pending ? '처리 중...' : '노쇼로 처리'}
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
            <tr key={schedule.id}>
              <Td>{schedule.workDate}</Td>
              <Td>
                <Badge {...ATTENDANCE[schedule.attendance]} />
              </Td>
              <Td>
                <div className="flex flex-wrap items-center gap-2">
                  {schedule.checkedBy === 'SYSTEM' && (
                    <span className="text-text-sub">자동 처리</span>
                  )}
                  {actions.attend === 'beforeWorkDate' && (
                    <Button variant="secondary" disabled>
                      작업일 전
                    </Button>
                  )}
                  {actions.attend === 'enabled' && (
                    <Button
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
                      variant="secondary"
                      disabled={mark.isPending}
                      onClick={() => setConfirming(schedule)}
                    >
                      노쇼
                    </Button>
                  )}
                  {typeof actions.noShow === 'object' && (
                    <Button variant="secondary" disabled>
                      {`${actions.noShow.waitsUntil}부터 노쇼 처리`}
                    </Button>
                  )}
                </div>
              </Td>
            </tr>
          );
        })}
      </Table>
      <p className="text-sm text-text-sub">{NOTICE}</p>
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
    <div className="flex flex-col gap-6 pb-10 pt-10">
      {id !== undefined && JOB_ID.test(id) ? (
        <AttendanceContent id={Number(id)} />
      ) : (
        <ApplicationNotFound />
      )}
    </div>
  );
}
