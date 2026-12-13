import { describe, expect, it } from 'vitest';
import type { ApplicationStatus } from '../../api/hooks/useJobs';
import { attendanceActions, type ScheduleTarget } from './attendanceActions';

const LAST = '2026-12-12';
const NO_SHOW_FROM = '2026-12-12T09:00:00+09:00';

function schedule(overrides: Partial<ScheduleTarget> = {}): ScheduleTarget {
  return { workDate: '2026-12-12', attendance: 'PENDING', noShowFrom: NO_SHOW_FROM, ...overrides };
}

function at(kst: string): Date {
  return new Date(`${kst}+09:00`);
}

function actions(
  now: string,
  target: ScheduleTarget = schedule(),
  status: ApplicationStatus = 'ACCEPTED',
  lastWorkDate = LAST,
) {
  return attendanceActions(status, lastWorkDate, target, at(now));
}

describe('attendanceActions', () => {
  it('[APP-04] Given 지원 ACCEPTED, 근무 PENDING, todayKst()가 workDate와 같음, When 판정, Then [출근] [노쇼]가 활성이다', () => {
    expect(actions('2026-12-12T12:00:00')).toEqual({ attend: 'enabled', noShow: 'enabled' });
  });

  it('[APP-04] (E-10) Given 지원 ACCEPTED, 근무 PENDING, workDate가 내일, When 판정, Then "작업일 전" 비활성이고 [노쇼]가 없다', () => {
    expect(actions('2026-12-11T23:59:00')).toEqual({ attend: 'beforeWorkDate', noShow: 'hidden' });
  });

  it.each(['ATTENDED', 'NO_SHOW', 'DISPUTED'] as const)(
    '[APP-04] Given 근무 %s, When 판정, Then [출근] [노쇼]가 없다',
    (attendance) => {
      expect(actions('2026-12-12T12:00:00', schedule({ attendance }))).toEqual({
        attend: 'hidden',
        noShow: 'hidden',
      });
    },
  );

  it.each<ApplicationStatus>(['COMPLETED', 'NO_SHOW'])(
    '[APP-04] Given 지원 %s이고 근무 PENDING, When 판정, Then [출근] [노쇼]가 없다',
    (status) => {
      expect(actions('2026-12-12T12:00:00', schedule(), status)).toEqual({
        attend: 'hidden',
        noShow: 'hidden',
      });
    },
  );

  it('[APP-04] (E-10) Given 오늘 PENDING 근무이고 지금이 noShowFrom 1분 전, When 판정, Then [출근]은 활성, [노쇼]는 "09:00"부터 대기다', () => {
    expect(actions('2026-12-12T08:59:00')).toEqual({
      attend: 'enabled',
      noShow: { waitsUntil: '09:00' },
    });
  });

  it('[APP-04] (E-10) Given 지금이 noShowFrom, When 판정, Then [노쇼]가 활성이다', () => {
    expect(actions('2026-12-12T09:00:00').noShow).toBe('enabled');
  });

  it('[APP-04] (E-10) Given PENDING 근무이고 todayKst()가 job.lastWorkDate + 3일, When 판정, Then [노쇼]가 있다', () => {
    expect(actions('2026-12-15T12:00:00')).toEqual({ attend: 'enabled', noShow: 'enabled' });
  });

  it('[APP-04] (E-10) Given todayKst()가 job.lastWorkDate + 4일, When 판정, Then [노쇼]가 없고 [출근]은 있다', () => {
    expect(actions('2026-12-16T00:00:00')).toEqual({ attend: 'enabled', noShow: 'hidden' });
  });

  it('[APP-04] (E-10) Given checkinType CODE인 오늘 PENDING 근무, When 판정, Then [출근]만 있고 [노쇼]가 없다', () => {
    expect(actions('2026-12-12T12:00:00', schedule({ checkinType: 'CODE' }))).toEqual({
      attend: 'enabled',
      noShow: 'hidden',
    });
  });

  it('[APP-04] (E-10) Given checkinType SELF인 오늘 PENDING 근무, When 판정, Then [출근] [노쇼]가 활성이다', () => {
    expect(actions('2026-12-12T12:00:00', schedule({ checkinType: 'SELF' }))).toEqual({
      attend: 'enabled',
      noShow: 'enabled',
    });
  });
});
