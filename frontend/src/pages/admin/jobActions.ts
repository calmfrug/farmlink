export type JobActionTarget = { status: string; lastWorkDate: string };

export function canHideJob({ status, lastWorkDate }: JobActionTarget, today: string): boolean {
  return (status === 'OPEN' || status === 'CLOSED') && today <= lastWorkDate;
}
