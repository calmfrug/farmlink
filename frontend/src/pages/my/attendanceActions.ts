import type { Attendance } from '../../api/hooks/useMyApplications';
import type { ApplicationStatus } from '../../api/hooks/useJobs';
import { addDays, formatDate, formatDateTime } from '../../lib/date';

export type ScheduleTarget = {
  workDate: string;
  attendance: Attendance;
  noShowFrom: string;
  checkinType?: 'SELF' | 'CODE' | null;
};

export type NoShowAction = 'hidden' | 'enabled' | { waitsUntil: string };

export type AttendanceActions = {
  attend: 'hidden' | 'enabled' | 'beforeWorkDate';
  noShow: NoShowAction;
};

const DISPUTE_DAYS = 3;
const HIDDEN: AttendanceActions = { attend: 'hidden', noShow: 'hidden' };

export function attendanceActions(
  applicationStatus: ApplicationStatus,
  lastWorkDate: string,
  schedule: ScheduleTarget,
  now: Date,
): AttendanceActions {
  if (applicationStatus !== 'ACCEPTED' || schedule.attendance !== 'PENDING') {
    return HIDDEN;
  }
  const today = formatDate(now.toISOString());
  if (today < schedule.workDate) {
    return { attend: 'beforeWorkDate', noShow: 'hidden' };
  }
  if (schedule.checkinType === 'CODE' || today > addDays(lastWorkDate, DISPUTE_DAYS)) {
    return { attend: 'enabled', noShow: 'hidden' };
  }
  if (now.getTime() < Date.parse(schedule.noShowFrom)) {
    return {
      attend: 'enabled',
      noShow: { waitsUntil: formatDateTime(schedule.noShowFrom).slice(-5) },
    };
  }
  return { attend: 'enabled', noShow: 'enabled' };
}
