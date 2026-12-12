import { describe, expect, it } from 'vitest';
import type { ApplicationStatus } from '../../api/hooks/useJobs';
import { myApplicationActions } from './myApplicationActions';

const LAST = '2026-12-24';

describe('myApplicationActions', () => {
  it('[APP-01] Given status APPLIED, When 판정, Then [취소]가 보인다', () => {
    expect(myApplicationActions('APPLIED', LAST, '2026-12-30').cancel).toBe(true);
  });

  it('[APP-01] (E-16) Given status ACCEPTED이고 todayKst()가 lastWorkDate와 같음, When 판정, Then [취소]가 보이고 다음 날이면 없다', () => {
    expect(myApplicationActions('ACCEPTED', LAST, '2026-12-24').cancel).toBe(true);
    expect(myApplicationActions('ACCEPTED', LAST, '2026-12-25').cancel).toBe(false);
  });

  it.each<ApplicationStatus>(['REJECTED', 'CANCELED', 'COMPLETED', 'NO_SHOW'])(
    '[APP-01] Given status %s, When 판정, Then [취소]가 없다',
    (status) => {
      expect(myApplicationActions(status, LAST, '2026-12-01').cancel).toBe(false);
    },
  );

  it.each<ApplicationStatus>(['ACCEPTED', 'COMPLETED', 'NO_SHOW'])(
    '[APP-04] Given status %s, When 판정, Then 근무일 펼치기가 있다',
    (status) => {
      expect(myApplicationActions(status, LAST, '2026-12-01').schedules).toBe(true);
    },
  );

  it.each<ApplicationStatus>(['APPLIED', 'REJECTED', 'CANCELED'])(
    '[APP-04] Given status %s, When 판정, Then 근무일 펼치기가 없다',
    (status) => {
      expect(myApplicationActions(status, LAST, '2026-12-01').schedules).toBe(false);
    },
  );
});
