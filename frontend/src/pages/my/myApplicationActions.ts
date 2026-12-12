import type { ApplicationStatus } from '../../api/hooks/useJobs';

export type MyApplicationActions = { cancel: boolean; schedules: boolean };

export function myApplicationActions(
  _status: ApplicationStatus,
  _lastWorkDate: string,
  _today: string,
): MyApplicationActions {
  return { cancel: false, schedules: false };
}
