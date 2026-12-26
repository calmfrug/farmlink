import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useApplication, useMarkAttendance, useSchedules } from '../../api/hooks/useMyApplications';
import type { ApplicationView, ScheduleView } from '../../api/hooks/useMyApplications';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { SideFirst } from '../../components/Columns';
import { DayMark } from '../../components/DayMark';
import { Lines } from '../../components/Lines';
import { PhoneLink } from '../../components/PhoneLink';
import { Rating } from '../../components/Rating';
import { Row, RowList } from '../../components/RowList';
import { StatusTag } from '../../components/StatusTag';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { Forbidden } from '../../components/Forbidden';
import { StatusPage } from '../../components/StatusPage';
import { Modal } from '../../components/Modal';
import { formatDate, formatShortDay, formatTime, weekdayOf } from '../../lib/date';
import { APPLICATION_STATUS, ATTENDANCE, CHECKED_BY, DISPUTE_STATUS } from '../../lib/labels';
import { attendanceActions } from './attendanceActions';
import { PersonName } from './personRow';
import { checkinText } from './ScheduleNotes';
import { workTimeOf } from '../../lib/workTime';
import { isEntityId } from '../../lib/ids';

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
    <section className="attendance-summary" aria-label="지원 요약">
      <p>
        <PersonName person={applicant} />
      </p>
      {typeof applicant.avgRating === 'number' && <Rating value={applicant.avgRating} />}
      <p>{application.job.title}</p>
      <StatusTag {...APPLICATION_STATUS[application.status]} />
    </section>
  );
}

function notesOf(schedule: ScheduleView, job: ApplicationView['job']): string[] {
  const { attendance, checkedBy } = schedule;
  const checkin = checkinText(schedule);
  const notes = [
    ...(checkin === null ? [] : [checkin]),
    ...(checkedBy === 'SYSTEM' || checkedBy === 'ADMIN' ? [CHECKED_BY[checkedBy]] : []),
    ...(attendance === 'DISPUTED' ? ['관리자 확인 중'] : []),
  ];
  return notes.length === 0 && attendance === 'PENDING' ? [workTimeOf(job)] : notes;
}

function ScheduleRow({
  application,
  schedule,
  now,
  pending,
  onAttend,
  onNoShow,
}: {
  application: ApplicationView;
  schedule: ScheduleView;
  now: Date;
  pending: boolean;
  onAttend: () => void;
  onNoShow: () => void;
}) {
  const { workDate, dispute } = schedule;
  const actions = attendanceActions(
    application.status,
    application.job.lastWorkDate,
    schedule,
    now,
  );
  const day = `${formatShortDay(workDate)} ${weekdayOf(workDate)}`;
  const isToday = workDate === formatDate(now.toISOString());
  return (
    <Row
      isHighlighted={isToday}
      start={<DayMark date={workDate} />}
      title={
        isToday ? (
          <>
            오늘<VisuallyHidden>, {day}</VisuallyHidden>
          </>
        ) : (
          day
        )
      }
      note={notesOf(schedule, application.job)}
      detail={
        dispute?.adminComment != null && <Lines text={dispute.adminComment} color="secondary" />
      }
      end={
        <>
          {actions.attend === 'beforeWorkDate' ? (
            <p>작업일 전</p>
          ) : (
            <StatusTag {...ATTENDANCE[schedule.attendance]} />
          )}
          {dispute != null && dispute.status !== 'RECEIVED' && (
            <StatusTag {...DISPUTE_STATUS[dispute.status]} />
          )}
          {actions.noShow === 'enabled' && (
            <Button variant="secondary" size="lg" disabled={pending} onClick={onNoShow}>
              노쇼
            </Button>
          )}
          {typeof actions.noShow === 'object' && (
            <Button variant="secondary" size="lg" disabled>
              {`${actions.noShow.waitsUntil}부터 노쇼 처리`}
            </Button>
          )}
          {actions.attend === 'enabled' && (
            <Button size="lg" disabled={pending} onClick={onAttend}>
              출근
            </Button>
          )}
        </>
      }
    />
  );
}

const CODE_HALF = 3;

function CheckinCode({ code }: { code: string }) {
  return (
    <aside className="card checkin-code" aria-label="오늘 현장 확인 코드">
      <p>오늘 현장 확인 코드</p>
      <strong>{`${code.slice(0, CODE_HALF)} ${code.slice(CODE_HALF)}`}</strong>
      <p>{CODE_NOTICE}</p>
    </aside>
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
        const today = formatDate(now.toISOString());
        const code = data.find(({ workDate }) => workDate === today)?.checkinCode;
        return (
          <>
            <SideFirst side={code != null && <CheckinCode code={code} />}>
              <RowList label="근무일">
                {data.map((schedule) => (
                  <ScheduleRow
                    key={schedule.id}
                    application={application}
                    schedule={schedule}
                    now={now}
                    pending={mark.isPending}
                    onAttend={() =>
                      mark.mutate({ scheduleId: schedule.id, attendance: 'ATTENDED' })
                    }
                    onNoShow={() => setConfirming(schedule)}
                  />
                ))}
              </RowList>
            </SideFirst>
            <footer className="attendance-notes">
              <p>{NOTICE}</p>
              <p>{DISPUTE_NOTICE}</p>
              {mark.data?.applicationStatus === 'ACCEPTED' &&
                data.every((schedule) => schedule.attendance !== 'PENDING') && (
                  <p>{AFTER_NO_SHOW_NOTICE}</p>
                )}
            </footer>
            {mark.data?.settlementId != null && (
              <Link to="/my/settlements?as=POSTER" className="attendance-link">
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
        if (applicant == null) {
          return <Forbidden home="user" />;
        }
        return (
          <>
            <Link to={`/my/jobs/${data.job.id}/applicants`} className="attendance-link">
              &lt; 지원자 관리
            </Link>
            <PageHeader
              title="출근 체크"
              action={
                applicant.phone != null && <PhoneLink phone={applicant.phone} label="전화하기" />
              }
            />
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
