import type { ApplicationStatus } from '../../api/hooks/useJobs';

export type ScheduleTarget = {
  workDate: string;
  attendance: 'PENDING' | 'ATTENDED' | 'NO_SHOW';
  noShowFrom: string;
};

export type NoShowAction = 'hidden' | 'enabled' | { waitsUntil: string };

export type AttendanceActions = {
  attend: 'hidden' | 'enabled' | 'beforeWorkDate';
  noShow: NoShowAction;
};

export function attendanceActions(
  _applicationStatus: ApplicationStatus,
  _lastWorkDate: string,
  _schedule: ScheduleTarget,
  _now: Date,
): AttendanceActions {
  return { attend: 'hidden', noShow: 'hidden' };
}
