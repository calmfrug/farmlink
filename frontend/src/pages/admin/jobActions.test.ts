import { describe, expect, it } from 'vitest';
import { jobActions } from './jobActions';

describe('관리자 공고 상세 버튼 판정', () => {
  it('[JOB-04] Given status PENDING이고 todayKst()가 firstWorkDate 전날, When 판정, Then [승인]과 [반려]가 활성이다', () => {
    expect(jobActions({ status: 'PENDING', firstWorkDate: '2026-12-20' }, '2026-12-19')).toEqual({
      approve: 'enabled',
      reject: true,
    });
  });

  it.each([
    ['같은 날', '2026-12-20'],
    ['지난 날', '2026-12-21'],
  ])(
    '[JOB-04] Given status PENDING이고 todayKst()가 firstWorkDate와 %s, When 판정, Then [승인]은 비활성이고 [반려]는 활성이다 (PRD 10절 D9)',
    (_case, today) => {
      expect(jobActions({ status: 'PENDING', firstWorkDate: '2026-12-20' }, today)).toEqual({
        approve: 'disabled',
        reject: true,
      });
    },
  );

  it.each(['OPEN', 'REJECTED', 'CANCELED', 'CLOSED', 'COMPLETED'])(
    '[JOB-04] Given status %s, When 판정, Then [승인] [반려]가 없다',
    (status) => {
      expect(jobActions({ status, firstWorkDate: '2026-12-20' }, '2026-12-19')).toEqual({
        approve: 'hidden',
        reject: false,
      });
    },
  );
});
