export type JobActionTarget = { status: string; firstWorkDate: string };
export type JobActions = { approve: 'hidden' | 'disabled' | 'enabled'; reject: boolean };

export function jobActions(_job: JobActionTarget, _today: string): JobActions {
  return { approve: 'hidden', reject: false };
}
