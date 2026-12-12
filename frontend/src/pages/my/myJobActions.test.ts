import { describe, expect, it } from 'vitest';
import type { JobStatus } from '../../api/hooks/useJobs';
import { myJobActions, type MyJobTarget } from './myJobActions';

const LAST = '2026-12-24';

function job(overrides: Partial<MyJobTarget> = {}): MyJobTarget {
  return { status: 'OPEN', lastWorkDate: LAST, editable: false, deletable: false, ...overrides };
}

describe('myJobActions', () => {
  it.each<JobStatus>(['OPEN', 'CLOSED', 'COMPLETED', 'CANCELED'])(
    '[JOB-01] Given status %s, When 판정, Then [지원자 관리]가 보인다',
    (status) => {
      expect(myJobActions(job({ status }), '2026-12-01').applicants).toBe(true);
    },
  );

  it.each<JobStatus>(['PENDING', 'REJECTED'])(
    '[JOB-01] Given status %s, When 판정, Then [지원자 관리]가 없다',
    (status) => {
      expect(myJobActions(job({ status }), '2026-12-01').applicants).toBe(false);
    },
  );

  it('[JOB-05] Given status PENDING, When 판정, Then [취소]가 보인다', () => {
    expect(myJobActions(job({ status: 'PENDING' }), '2026-12-30').cancel).toBe(true);
  });

  it('[JOB-05] (E-16) Given status OPEN이고 todayKst()가 lastWorkDate와 같음, When 판정, Then [취소]가 보이고 다음 날이면 없다', () => {
    expect(myJobActions(job({ status: 'OPEN' }), LAST).cancel).toBe(true);
    expect(myJobActions(job({ status: 'OPEN' }), '2026-12-25').cancel).toBe(false);
  });

  it('[JOB-05] (E-16) Given status CLOSED이고 todayKst() <= lastWorkDate, When 판정, Then [취소]가 보이고 다음 날이면 없다', () => {
    expect(myJobActions(job({ status: 'CLOSED' }), '2026-12-20').cancel).toBe(true);
    expect(myJobActions(job({ status: 'CLOSED' }), LAST).cancel).toBe(true);
    expect(myJobActions(job({ status: 'CLOSED' }), '2026-12-25').cancel).toBe(false);
  });

  it.each<JobStatus>(['COMPLETED', 'CANCELED', 'REJECTED'])(
    '[JOB-05] Given status %s이고 todayKst() <= lastWorkDate, When 판정, Then [취소]가 없다',
    (status) => {
      expect(myJobActions(job({ status }), '2026-12-01').cancel).toBe(false);
    },
  );

  it('[JOB-01] Given editable과 deletable, When 판정, Then true일 때만 [수정] [삭제]가 보인다', () => {
    expect(myJobActions(job({ editable: true, deletable: true }), '2026-12-01')).toMatchObject({
      edit: true,
      delete: true,
    });
    expect(myJobActions(job({ editable: false, deletable: false }), '2026-12-01')).toMatchObject({
      edit: false,
      delete: false,
    });
    expect(
      myJobActions(job({ editable: undefined, deletable: undefined }), '2026-12-01'),
    ).toMatchObject({
      edit: false,
      delete: false,
    });
  });
});
