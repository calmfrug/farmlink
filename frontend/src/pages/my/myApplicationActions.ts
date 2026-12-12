import type { ApplicationStatus } from '../../api/hooks/useJobs';

export type MyApplicationActions = { cancel: boolean; schedules: boolean };

const SCHEDULE_STATUSES: readonly ApplicationStatus[] = ['ACCEPTED', 'COMPLETED', 'NO_SHOW'];

export function myApplicationActions(
  status: ApplicationStatus,
  lastWorkDate: string,
  today: string,
): MyApplicationActions {
  return {
    cancel: status === 'APPLIED' || (status === 'ACCEPTED' && today <= lastWorkDate),
    schedules: SCHEDULE_STATUSES.includes(status),
  };
}
