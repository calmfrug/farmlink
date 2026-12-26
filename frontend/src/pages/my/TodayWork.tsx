import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { Clock, MapPin, Phone } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import {
  useTodayWork,
  type ApplicationView,
  type ScheduleView,
} from '../../api/hooks/useMyApplications';
import { AreaError } from '../../components/AreaError';
import { Button } from '../../components/Button';
import { DayMark } from '../../components/DayMark';
import { RefetchNotice } from '../../components/QueryArea';
import { StatusTag } from '../../components/StatusTag';
import { formatDay, formatTime } from '../../lib/date';
import { ATTENDANCE } from '../../lib/labels';
import { workTimeOf } from '../../lib/workTime';
import { contactOf } from './applicantActions';
import { CheckInModal } from './CheckInModal';

function CallPoster({ item }: { item: ApplicationView }) {
  const contact = contactOf(item.status, item.poster?.phone);
  if (contact.kind === 'text') {
    return <p className="sub">구인자 연락처 미등록</p>;
  }
  return (
    <a className="button-link" href={`tel:${contact.phone}`}>
      <Phone size={18} aria-hidden="true" />
      {item.poster?.name} 님께 전화
    </a>
  );
}

function TodayCard({ item, schedule }: { item: ApplicationView; schedule: ScheduleView }) {
  const [isCheckingIn, setIsCheckingIn] = useState(false);
  return (
    <section className="card today-work" aria-label="오늘 일하는 날">
      <DayMark date={schedule.workDate} />
      <header>
        <p>
          오늘 일하는 날<VisuallyHidden> {formatDay(schedule.workDate)}</VisuallyHidden>
        </p>
        <h2>
          <Link to={`/jobs/${item.job.id}`}>{item.job.title}</Link>
        </h2>
        <ul>
          <li>
            <Clock size={20} aria-hidden="true" />
            {workTimeOf(item.job)}
          </li>
          {item.workAddress != null && (
            <li>
              <MapPin size={20} aria-hidden="true" />
              {item.workAddress}
            </li>
          )}
        </ul>
      </header>
      <footer>
        {schedule.attendance !== 'PENDING' && <StatusTag {...ATTENDANCE[schedule.attendance]} />}
        {schedule.checkinAt != null && <p>{formatTime(schedule.checkinAt)}에 신고했어요</p>}
        {schedule.checkinAvailable && (
          <Button size="lg" onClick={() => setIsCheckingIn(true)}>
            출근 신고
          </Button>
        )}
        <CallPoster item={item} />
      </footer>
      {isCheckingIn && (
        <CheckInModal
          applicationId={item.id}
          schedule={schedule}
          onClose={() => setIsCheckingIn(false)}
        />
      )}
    </section>
  );
}

export function TodayWork() {
  const today = useTodayWork();
  if (today.isLoadingError) {
    return (
      <AreaError
        error={today.error}
        message="오늘 근무를 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요."
        onRetry={() => void today.refetch()}
      />
    );
  }
  const item = today.data?.application;
  if (item?.todaySchedule == null) {
    return null;
  }
  return (
    <>
      <RefetchNotice query={today} />
      <TodayCard item={item} schedule={item.todaySchedule} />
    </>
  );
}
