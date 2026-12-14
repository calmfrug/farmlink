import { describe, expect, it } from 'vitest';
import { ADMIN_ACTION } from '../../lib/labels';
import { memberActions, type MemberActionTarget } from './memberActions';

const USER_ACTIVE: MemberActionTarget = { memberType: 'USER', status: 'ACTIVE' };
const USER_SUSPENDED: MemberActionTarget = { memberType: 'USER', status: 'SUSPENDED' };
const USER_WITHDRAWN: MemberActionTarget = { memberType: 'USER', status: 'WITHDRAWN' };
const ADMIN_ACTIVE: MemberActionTarget = { memberType: 'ADMIN', status: 'ACTIVE' };

describe('회원 상세 버튼 판정', () => {
  it('[MEM-06] Given status ACTIVE·SUSPENDED와 WITHDRAWN, When 렌더, Then WITHDRAWN만 [수정]이 없다', () => {
    expect(memberActions(USER_ACTIVE).edit).toBe(true);
    expect(memberActions(USER_SUSPENDED).edit).toBe(true);
    expect(memberActions(ADMIN_ACTIVE).edit).toBe(true);
    expect(memberActions(USER_WITHDRAWN).edit).toBe(false);
  });

  it('[MEM-06] Given USER ACTIVE, When 렌더, Then [정지]가 보이고 [해제]가 없다', () => {
    const actions = memberActions(USER_ACTIVE);

    expect(actions.suspend).toBe(true);
    expect(actions.resume).toBe(false);
  });

  it('[MEM-06] Given USER SUSPENDED, When 렌더, Then [해제]가 보이고 [정지]가 없다', () => {
    const actions = memberActions(USER_SUSPENDED);

    expect(actions.resume).toBe(true);
    expect(actions.suspend).toBe(false);
  });

  it('[MEM-06] Given USER WITHDRAWN, When 렌더, Then [정지], [해제], [탈퇴 처리], [등급 지정], [수정]이 모두 없다', () => {
    expect(memberActions(USER_WITHDRAWN)).toEqual({
      edit: false,
      suspend: false,
      resume: false,
      withdraw: false,
      grade: false,
      resetPassword: false,
    });
  });

  it.each<MemberActionTarget>([ADMIN_ACTIVE, { memberType: 'ADMIN', status: 'SUSPENDED' }])(
    '[MEM-06] Given ADMIN 회원(%o), When 렌더, Then [정지], [해제], [탈퇴 처리], [등급 지정]이 없다 (PRD 10절 D14)',
    (member) => {
      const actions = memberActions(member);

      expect(actions.suspend).toBe(false);
      expect(actions.resume).toBe(false);
      expect(actions.withdraw).toBe(false);
      expect(actions.grade).toBe(false);
    },
  );

  it('[MEM-06] Given USER ACTIVE·SUSPENDED, When 렌더, Then [탈퇴 처리]와 [등급 지정]이 보인다', () => {
    for (const member of [USER_ACTIVE, USER_SUSPENDED]) {
      expect(memberActions(member).withdraw).toBe(true);
      expect(memberActions(member).grade).toBe(true);
    }
  });

  it('[MEM-11] Given memberType USER이고 status ACTIVE, SUSPENDED 각각, When 렌더, Then [임시 비밀번호 발급]이 보인다. WITHDRAWN과 ADMIN은 없다', () => {
    expect(memberActions(USER_ACTIVE).resetPassword).toBe(true);
    expect(memberActions(USER_SUSPENDED).resetPassword).toBe(true);
    expect(memberActions(USER_WITHDRAWN).resetPassword).toBe(false);
    expect(memberActions(ADMIN_ACTIVE).resetPassword).toBe(false);
  });

  it('[MEM-11] Given 변경 이력의 action PASSWORD_RESET, When 렌더, Then 라벨이 "임시 비밀번호 발급"이다', () => {
    expect(ADMIN_ACTION.PASSWORD_RESET).toBe('임시 비밀번호 발급');
  });

  it('[MEM-12] Given 변경 이력의 action RESET_DISMISS, When 렌더, Then 라벨이 "재설정 요청 무시"다', () => {
    expect(ADMIN_ACTION.RESET_DISMISS).toBe('재설정 요청 무시');
  });
});
