import type { JobDetail } from '../../api/hooks/useJobs';
import type { Me } from '../../auth/AuthContext';

export type ApplyTarget = Pick<
  JobDetail,
  'status' | 'firstWorkDate' | 'lastWorkDate' | 'poster' | 'myApplication'
>;

export type ApplyButton =
  | { kind: 'login' }
  | { kind: 'apply' }
  | { kind: 'cancel'; applicationId: number }
  | { kind: 'disabled'; label: '재지원 불가' | '마감됨' }
  | { kind: 'none' };

export function decideApplyButton(_job: ApplyTarget, _me: Me | null, _today: string): ApplyButton {
  return { kind: 'none' };
}
