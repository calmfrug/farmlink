export type SettlementRole = 'WORKER' | 'POSTER';
export type SettlementState = 'UNPAID' | 'PAID';

export function canMarkPaid(_role: SettlementRole, _status: SettlementState): boolean {
  return false;
}
