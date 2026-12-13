import type { ScheduleView } from '../../api/hooks/useMyApplications';
import { Badge } from '../../components/Badge';
import { formatDateTime } from '../../lib/date';
import { CHECKED_BY, CHECKIN_TYPE, DISPUTE_STATUS } from '../../lib/labels';

const TIME_LENGTH = 5;

function checkinText(schedule: ScheduleView): string | null {
  if (schedule.checkinAt == null) {
    return null;
  }
  const time = formatDateTime(schedule.checkinAt).slice(-TIME_LENGTH);
  const type = schedule.checkinType == null ? '' : ` (${CHECKIN_TYPE[schedule.checkinType]})`;
  return `출근 신고 ${time}${type}`;
}

export function ScheduleNotes({ schedule }: { schedule: ScheduleView }) {
  const { checkedBy, dispute } = schedule;
  const checkin = checkinText(schedule);
  return (
    <>
      {(checkedBy === 'SYSTEM' || checkedBy === 'ADMIN') && (
        <span className="text-text-sub">{CHECKED_BY[checkedBy]}</span>
      )}
      {checkin !== null && <span className="text-text-sub">{checkin}</span>}
      {dispute !== undefined && <Badge {...DISPUTE_STATUS[dispute.status]} />}
      {dispute?.adminComment != null && (
        <span className="text-text-sub">{dispute.adminComment}</span>
      )}
    </>
  );
}
