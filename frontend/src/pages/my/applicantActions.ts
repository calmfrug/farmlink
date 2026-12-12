import type { ApplicationStatus } from '../../api/hooks/useJobs';

export type ApplicantJob = { firstWorkDate: string; lastWorkDate: string };

export type ApplicantActions = {
  accept: 'enabled' | 'disabled' | 'hidden';
  reject: boolean;
  cancel: boolean;
  attendance: boolean;
};

export type Contact = { kind: 'tel'; phone: string } | { kind: 'text'; text: '미등록' | '-' };

const ATTENDANCE_STATUSES: readonly ApplicationStatus[] = ['ACCEPTED', 'COMPLETED', 'NO_SHOW'];

export function applicantActions(
  status: ApplicationStatus,
  job: ApplicantJob,
  today: string,
): ApplicantActions {
  const applied = status === 'APPLIED';
  return {
    accept: !applied ? 'hidden' : today >= job.firstWorkDate ? 'disabled' : 'enabled',
    reject: applied,
    cancel: status === 'ACCEPTED' && today <= job.lastWorkDate,
    attendance: ATTENDANCE_STATUSES.includes(status),
  };
}

export function contactOf(status: ApplicationStatus, phone: string | null | undefined): Contact {
  if (typeof phone === 'string' && phone !== '') {
    return { kind: 'tel', phone };
  }
  return { kind: 'text', text: status === 'ACCEPTED' ? '미등록' : '-' };
}
