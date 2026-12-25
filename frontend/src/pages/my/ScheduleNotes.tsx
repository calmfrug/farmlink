import type { ScheduleView } from '../../api/hooks/useMyApplications';
import { Text } from '@astryxdesign/core/Text';
import { Badge } from '../../components/Badge';
import { formatTime } from '../../lib/date';
import { CHECKED_BY, CHECKIN_TYPE, DISPUTE_STATUS } from '../../lib/labels';
import { Lines } from '../../components/Lines';

function checkinText(schedule: ScheduleView): string | null {
  if (schedule.checkinAt == null) {
    return null;
  }
  const time = formatTime(schedule.checkinAt);
  const type = schedule.checkinType == null ? '' : ` (${CHECKIN_TYPE[schedule.checkinType]})`;
  return `출근 신고 ${time}${type}`;
}

export function ScheduleNotes({
  schedule,
  hideReceived = false,
}: {
  schedule: ScheduleView;
  hideReceived?: boolean;
}) {
  const { checkedBy, dispute } = schedule;
  const checkin = checkinText(schedule);
  return (
    <>
      {(checkedBy === 'SYSTEM' || checkedBy === 'ADMIN') && (
        <Text color="secondary">{CHECKED_BY[checkedBy]}</Text>
      )}
      {checkin !== null && <Text color="secondary">{checkin}</Text>}
      {dispute != null && !(hideReceived && dispute.status === 'RECEIVED') && (
        <Badge {...DISPUTE_STATUS[dispute.status]} />
      )}
      {dispute?.adminComment != null && <Lines text={dispute.adminComment} color="secondary" />}
    </>
  );
}
