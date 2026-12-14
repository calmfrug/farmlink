import { describe, expect, it } from 'vitest';
import { canHideJob } from './jobActions';

describe('관리자 공고 상세 [내리기] 판정', () => {
  it.each(['OPEN', 'CLOSED'])(
    '[JOB-04] Given status %s이고 todayKst()가 lastWorkDate 전날, When 판정, Then [내리기]가 보인다',
    (status) => {
      expect(canHideJob({ status, lastWorkDate: '2026-12-20' }, '2026-12-19')).toBe(true);
    },
  );

  it('[JOB-04] (E-16) Given status OPEN이고 todayKst()가 lastWorkDate와 같음, When 판정, Then [내리기]가 보이고 다음 날이면 없다', () => {
    expect(canHideJob({ status: 'OPEN', lastWorkDate: '2026-12-20' }, '2026-12-20')).toBe(true);
    expect(canHideJob({ status: 'OPEN', lastWorkDate: '2026-12-20' }, '2026-12-21')).toBe(false);
  });

  it.each(['HIDDEN', 'COMPLETED', 'CANCELED'])(
    '[JOB-04] Given status %s, When 판정, Then [내리기]가 없다',
    (status) => {
      expect(canHideJob({ status, lastWorkDate: '2026-12-20' }, '2026-12-19')).toBe(false);
    },
  );
});
