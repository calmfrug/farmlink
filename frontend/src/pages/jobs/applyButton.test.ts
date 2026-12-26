import { describe, expect, it } from 'vitest';
import type { JobDetail } from '../../api/hooks/useJobs';
import type { Me } from '../../auth/AuthContext';
import { memberOf } from '../../testing/session';
import { decideApplyButton, type ApplyTarget } from './applyButton';

const WORKER: Me = { ...memberOf('USER'), id: 2, name: '이일꾼' };

function target(overrides: Partial<ApplyTarget> = {}): ApplyTarget {
  return {
    status: 'OPEN',
    firstWorkDate: '2026-12-20',
    lastWorkDate: '2026-12-24',
    poster: { id: 1, name: '김농부', gradeCode: 'GOOD', completedCount: 3 },
    myApplication: null,
    ...overrides,
  };
}

function applied(status: NonNullable<JobDetail['myApplication']>['status']) {
  return { id: 30, status, workDates: [] };
}

describe('decideApplyButton', () => {
  it('[APP-01] (E-16) Given myApplication.status ACCEPTED이고 todayKst()가 lastWorkDate와 같음, When 판정, Then [지원 취소]다', () => {
    const job = target({ status: 'CLOSED', myApplication: applied('ACCEPTED') });

    expect(decideApplyButton(job, WORKER, '2026-12-24')).toEqual({
      kind: 'cancel',
      applicationId: 30,
    });
  });

  it('[APP-01] (E-16) Given myApplication.status ACCEPTED이고 todayKst()가 lastWorkDate 다음 날, When 판정, Then 버튼이 없다', () => {
    const job = target({ status: 'CLOSED', myApplication: applied('ACCEPTED') });

    expect(decideApplyButton(job, WORKER, '2026-12-25')).toEqual({ kind: 'none' });
  });

  it('[APP-01] Given myApplication.status REJECTED, When 판정, Then 비활성 버튼 "재지원 불가"다', () => {
    const job = target({ myApplication: applied('REJECTED') });

    expect(decideApplyButton(job, WORKER, '2026-12-10')).toEqual({
      kind: 'disabled',
      label: '재지원 불가',
    });
  });

  it('[APP-01] Given myApplication null이고 status CLOSED, When 판정, Then 비활성 버튼 "마감됨"이다', () => {
    const job = target({ status: 'CLOSED' });

    expect(decideApplyButton(job, WORKER, '2026-12-10')).toEqual({
      kind: 'disabled',
      label: '마감됨',
    });
  });

  it.each([
    ['firstWorkDate와 같음', '2026-12-20', { kind: 'disabled', label: '마감됨' }],
    ['firstWorkDate 전날', '2026-12-19', { kind: 'apply' }],
  ])(
    '[APP-01] Given myApplication null, status OPEN, todayKst()가 %s, When 판정, Then 판정 6, 7 경계대로다',
    (_name, today, expected) => {
      expect(decideApplyButton(target(), WORKER, today)).toEqual(expected);
    },
  );

  it.each(['CANCELED', 'COMPLETED', 'NO_SHOW'] as const)(
    '[APP-01] Given myApplication.status %s이고 status OPEN, When 판정, Then [지원하기]다',
    (status) => {
      const job = target({ myApplication: applied(status) });

      expect(decideApplyButton(job, WORKER, '2026-12-10')).toEqual({ kind: 'apply' });
    },
  );

  it('[APP-01] Given myApplication.status REJECTED이고 status CLOSED, When 판정, Then 판정 순서 5가 6보다 먼저라 "재지원 불가"다', () => {
    const job = target({ status: 'CLOSED', myApplication: applied('REJECTED') });

    expect(decideApplyButton(job, WORKER, '2026-12-10')).toEqual({
      kind: 'disabled',
      label: '재지원 불가',
    });
  });
});
