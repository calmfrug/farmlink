export type JobActionTarget = { status: string; firstWorkDate: string };
export type JobActions = { approve: 'hidden' | 'disabled' | 'enabled'; reject: boolean };

export function jobActions({ status, firstWorkDate }: JobActionTarget, today: string): JobActions {
  if (status !== 'PENDING') {
    return { approve: 'hidden', reject: false };
  }
  return { approve: today >= firstWorkDate ? 'disabled' : 'enabled', reject: true };
}
