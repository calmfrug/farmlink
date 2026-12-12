import type { JobDetail } from '../../api/hooks/useJobs';
import type { Me } from '../../auth/AuthContext';

export type ApplyTarget = Pick<
  JobDetail,
  'status' | 'firstWorkDate' | 'lastWorkDate' | 'poster' | 'myApplication'
>;

export type Viewer = 'guest' | 'admin' | 'owner' | 'user';

export type ApplyButton =
  | { kind: 'login' }
  | { kind: 'apply' }
  | { kind: 'cancel'; applicationId: number }
  | { kind: 'disabled'; label: '재지원 불가' | '마감됨' }
  | { kind: 'none' };

export function viewerOf(job: Pick<JobDetail, 'poster'>, me: Me | null): Viewer {
  if (me === null) {
    return 'guest';
  }
  if (me.memberType === 'ADMIN') {
    return 'admin';
  }
  return me.id === job.poster.id ? 'owner' : 'user';
}

export function decideApplyButton(job: ApplyTarget, me: Me | null, today: string): ApplyButton {
  switch (viewerOf(job, me)) {
    case 'guest':
      return { kind: 'login' };
    case 'admin':
    case 'owner':
      return { kind: 'none' };
    case 'user':
      return decideForWorker(job, today);
  }
}

function decideForWorker(job: ApplyTarget, today: string): ApplyButton {
  const application = job.myApplication;
  if (application?.status === 'APPLIED') {
    return { kind: 'cancel', applicationId: application.id };
  }
  if (application?.status === 'ACCEPTED') {
    return today <= job.lastWorkDate
      ? { kind: 'cancel', applicationId: application.id }
      : { kind: 'none' };
  }
  if (application?.status === 'REJECTED') {
    return { kind: 'disabled', label: '재지원 불가' };
  }
  if (job.status !== 'OPEN' || today >= job.firstWorkDate) {
    return { kind: 'disabled', label: '마감됨' };
  }
  return { kind: 'apply' };
}
