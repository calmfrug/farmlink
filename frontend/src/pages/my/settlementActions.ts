export type SettlementRole = 'WORKER' | 'POSTER';
export type SettlementState = 'UNPAID' | 'PAID';

export function canMarkPaid(role: SettlementRole, status: SettlementState): boolean {
  return role === 'POSTER' && status === 'UNPAID';
}
