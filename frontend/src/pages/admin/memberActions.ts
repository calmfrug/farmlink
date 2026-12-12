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

export function memberActions(_member: MemberActionTarget): MemberActions {
  return {
    edit: false,
    suspend: false,
    resume: false,
    withdraw: false,
    grade: false,
    resetPassword: false,
  };
}
