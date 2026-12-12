import type { ApplicationStatus } from '../../api/hooks/useJobs';

export type ApplicantJob = { firstWorkDate: string; lastWorkDate: string };

export type ApplicantActions = {
  accept: 'enabled' | 'disabled' | 'hidden';
  reject: boolean;
  cancel: boolean;
  attendance: boolean;
};

export type Contact = { kind: 'tel'; phone: string } | { kind: 'text'; text: '미등록' | '-' };

export function applicantActions(
  _status: ApplicationStatus,
  _job: ApplicantJob,
  _today: string,
): ApplicantActions {
  return { accept: 'hidden', reject: false, cancel: false, attendance: false };
}

export function contactOf(_status: ApplicationStatus, _phone: string | null | undefined): Contact {
  return { kind: 'text', text: '-' };
}
