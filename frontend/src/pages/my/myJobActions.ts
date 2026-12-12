import type { JobStatus } from '../../api/hooks/useJobs';

export type MyJobTarget = {
  status: JobStatus;
  lastWorkDate: string;
  editable?: boolean;
  deletable?: boolean;
};

export type MyJobActions = { applicants: boolean; edit: boolean; delete: boolean; cancel: boolean };

export function myJobActions(_job: MyJobTarget, _today: string): MyJobActions {
  return { applicants: false, edit: false, delete: false, cancel: false };
}
