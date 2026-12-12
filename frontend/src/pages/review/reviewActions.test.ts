import { describe, expect, it } from 'vitest';
import type { ApplicationStatus } from '../../api/hooks/useJobs';
import { reviewStateOf, type ReviewRole, type ReviewState } from './reviewActions';

function stateOf(
  status: ApplicationStatus,
  role: ReviewRole,
  flags: { reviewable?: boolean; myReviewWritten?: boolean } = {},
): ReviewState {
  return reviewStateOf({ status, role, reviewable: false, myReviewWritten: false, ...flags });
}

describe('reviewActions', () => {
  it('[REV-01] Given reviewable true, When 판정, Then 폼이다', () => {
    expect(stateOf('COMPLETED', 'WORKER', { reviewable: true })).toBe('form');
  });

  it('[REV-01] Given myReviewWritten true, When 판정, Then "평가 완료"다', () => {
    expect(stateOf('COMPLETED', 'WORKER', { myReviewWritten: true })).toBe('written');
  });

  it.each<[ApplicationStatus, ReviewRole]>([
    ['COMPLETED', 'WORKER'],
    ['COMPLETED', 'POSTER'],
    ['NO_SHOW', 'POSTER'],
  ])(
    '[REV-01] (E-07) Given reviewable false, status %s, 내 역할 %s, When 판정, Then 기간이 지난 것이다',
    (status, role) => {
      expect(stateOf(status, role)).toBe('closed');
    },
  );

  it.each<[ApplicationStatus, ReviewRole]>([
    ['NO_SHOW', 'WORKER'],
    ['ACCEPTED', 'WORKER'],
    ['APPLIED', 'POSTER'],
    ['CANCELED', 'POSTER'],
  ])(
    '[REV-01] (E-07) Given reviewable false, status %s, 내 역할 %s, When 판정, Then 평가할 수 없는 지원이다',
    (status, role) => {
      expect(stateOf(status, role)).toBe('unavailable');
    },
  );
});
