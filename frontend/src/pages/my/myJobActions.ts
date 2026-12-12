import type { JobStatus } from '../../api/hooks/useJobs';

export type MyJobTarget = {
  status: JobStatus;
  lastWorkDate: string;
  editable?: boolean | null;
  deletable?: boolean | null;
};

export type MyJobActions = { applicants: boolean; edit: boolean; delete: boolean; cancel: boolean };

const APPLICANT_STATUSES: readonly JobStatus[] = ['OPEN', 'CLOSED', 'COMPLETED', 'CANCELED'];

function cancelable(job: MyJobTarget, today: string): boolean {
  switch (job.status) {
    case 'PENDING':
      return true;
    case 'OPEN':
    case 'CLOSED':
      return today <= job.lastWorkDate;
    case 'COMPLETED':
    case 'CANCELED':
    case 'REJECTED':
      return false;
  }
}

export function myJobActions(job: MyJobTarget, today: string): MyJobActions {
  return {
    applicants: APPLICANT_STATUSES.includes(job.status),
    edit: job.editable === true,
    delete: job.deletable === true,
    cancel: cancelable(job, today),
  };
}
