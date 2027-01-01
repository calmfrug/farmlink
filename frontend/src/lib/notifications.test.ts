import { describe, expect, it } from 'vitest';
import { notificationPath } from './notifications';

const JOB = 101;

const TABLE: readonly (readonly [string, string])[] = [
  ['APPLICATION_RECEIVED', `/my/jobs/${JOB}/applicants`],
  ['APPLICATION_ACCEPTED', '/my/applications'],
  ['APPLICATION_REJECTED', '/my/applications'],
  ['APPLICATION_CANCELED_BY_WORKER', `/my/jobs/${JOB}/applicants`],
  ['APPLICATION_CANCELED_BY_POSTER', '/my/applications'],
  ['REMAINING_DAYS_CANCELED', `/my/jobs/${JOB}/applicants`],
  ['JOB_CANCELED', '/my/applications'],
  ['JOB_HIDDEN', `/jobs/${JOB}`],
  ['JOB_HIDDEN_TO_WORKER', '/my/applications'],
  ['QUESTION_RECEIVED', `/jobs/${JOB}`],
  ['QUESTION_ANSWERED', `/jobs/${JOB}`],
  ['SETTLEMENT_PAID', '/my/settlements?as=WORKER'],
];

const ATTENDANCE_TABLE: readonly (readonly [string, string])[] = [
  ['ATTENDANCE_NO_SHOW', '/my/applications'],
  ['ATTENDANCE_DISPUTED', `/my/jobs/${JOB}/applicants`],
  ['DISPUTE_RESULT_TO_POSTER', `/my/jobs/${JOB}/applicants`],
  ['DISPUTE_RESULT_TO_WORKER', '/my/applications'],
  ['AUTO_ATTENDANCE_SOON', `/my/jobs/${JOB}/applicants`],
  ['AUTO_ATTENDED', `/my/jobs/${JOB}/applicants`],
  ['APPLICATION_EXPIRED', '/my/applications'],
  ['APPLICATION_RECRUITING_CLOSED', '/my/applications'],
  ['BACKFILL_ACCEPTED_TO_WORKER', '/my/applications'],
  ['BACKFILL_ACCEPTED_TO_POSTER', `/my/jobs/${JOB}/applicants`],
];

const OFFER_TABLE: readonly (readonly [string, string])[] = [
  ['OFFER_RECEIVED', '/my/offers'],
  ['OFFER_CANCELED', '/my/offers'],
  ['OFFER_ACCEPTED', `/my/jobs/${JOB}/applicants`],
  ['OFFER_DECLINED', `/my/jobs/${JOB}/applicants?tab=offers`],
];

const BLIND_TABLE: readonly (readonly [string, string])[] = [
  ['JOB_BLINDED', `/jobs/${JOB}`],
  ['JOB_UNBLINDED', `/jobs/${JOB}`],
  ['SEEKER_POST_BLINDED', '/my/seeker-posts'],
  ['SEEKER_POST_UNBLINDED', '/my/seeker-posts'],
  ['SEEKER_POST_HIDDEN', '/my/seeker-posts'],
];

describe('알림 이동 경로', () => {
  it.each(BLIND_TABLE)('[NOT-02] Given type %s, When 경로 함수 호출, Then %s다', (type, path) => {
    expect(notificationPath(type, JOB)).toBe(path);
  });

  it.each(['SEEKER_POST_BLINDED', 'SEEKER_POST_UNBLINDED', 'SEEKER_POST_HIDDEN'])(
    '[NOT-02] Given jobPostId가 null인 %s, When 경로 함수 호출, Then /my/seeker-posts다',
    (type) => {
      expect(notificationPath(type, null)).toBe('/my/seeker-posts');
    },
  );

  it('[NOT-02] Given jobPostId가 null인 공고 알림, When 경로 함수 호출, Then null이다', () => {
    expect(notificationPath('JOB_BLINDED', null)).toBeNull();
  });

  it.each(['GRADE_UP', 'GRADE_DOWN'])(
    '[GRD-08] Given jobPostId가 null인 %s 알림, When 경로 함수 호출, Then /my다',
    (type) => {
      expect(notificationPath(type, null)).toBe('/my');
    },
  );

  it('[NOT-06] Given WORK_REMINDER 알림, When 경로 함수 호출, Then /my/applications다', () => {
    expect(notificationPath('WORK_REMINDER', JOB)).toBe('/my/applications');
    expect(notificationPath('WORK_REMINDER', null)).toBe('/my/applications');
  });

  it.each(OFFER_TABLE)('[SEK-03] Given type %s, When 경로 함수 호출, Then %s다', (type, path) => {
    expect(notificationPath(type, JOB)).toBe(path);
  });

  it.each(TABLE)('[NOT-01] Given type %s, When 경로 함수 호출, Then %s다', (type, path) => {
    expect(notificationPath(type, JOB)).toBe(path);
  });

  it.each(['SOMETHING_NEW', ''])(
    '[NOT-01] Given 표에 없는 type "%s", When 경로 함수 호출, Then null이다',
    (type) => {
      expect(notificationPath(type, JOB)).toBeNull();
    },
  );

  it.each(ATTENDANCE_TABLE)(
    '[NOT-02] Given type %s, When 경로 함수 호출, Then %s다',
    (type, path) => {
      expect(notificationPath(type, JOB)).toBe(path);
    },
  );
});
