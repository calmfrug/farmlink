export type MemberActionTarget = {
  memberType: 'USER' | 'ADMIN';
  status: 'ACTIVE' | 'SUSPENDED' | 'WITHDRAWN';
};

export type MemberActions = {
  edit: boolean;
  suspend: boolean;
  resume: boolean;
  withdraw: boolean;
  grade: boolean;
  resetPassword: boolean;
};

export function memberActions({ memberType, status }: MemberActionTarget): MemberActions {
  const notWithdrawn = status !== 'WITHDRAWN';
  const user = memberType === 'USER';
  return {
    edit: notWithdrawn,
    suspend: user && status === 'ACTIVE',
    resume: user && status === 'SUSPENDED',
    withdraw: user && notWithdrawn,
    grade: user && notWithdrawn,
    resetPassword: user && notWithdrawn,
  };
}
