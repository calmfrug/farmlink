import { describe, expect, it } from 'vitest';
import type { ApplicationStatus } from '../../api/hooks/useJobs';
import { applicantActions, contactOf, type ApplicantJob } from './applicantActions';

const JOB: ApplicantJob = { firstWorkDate: '2026-12-20', lastWorkDate: '2026-12-24' };

describe('applicantActions', () => {
  it('[APP-02] Given status APPLIED이고 todayKst()가 firstWorkDate 전날, When 판정, Then [수락] [거절]이 보이고 [수락]이 활성이다', () => {
    expect(applicantActions('APPLIED', JOB, '2026-12-19')).toMatchObject({
      accept: 'enabled',
      reject: true,
    });
  });

  it('[APP-02] Given status APPLIED이고 todayKst()가 firstWorkDate와 같음, When 판정, Then [수락]이 비활성이다 (PRD 6절 날짜 규칙)', () => {
    expect(applicantActions('APPLIED', JOB, '2026-12-20')).toMatchObject({
      accept: 'disabled',
      reject: true,
    });
  });

  it('[APP-02] (E-16) Given status ACCEPTED이고 todayKst() <= job.lastWorkDate, When 판정, Then [취소]가 보이고 다음 날이면 없다', () => {
    expect(applicantActions('ACCEPTED', JOB, '2026-12-01').cancel).toBe(true);
    expect(applicantActions('ACCEPTED', JOB, '2026-12-24').cancel).toBe(true);
    expect(applicantActions('ACCEPTED', JOB, '2026-12-25').cancel).toBe(false);
  });

  it.each<ApplicationStatus>(['ACCEPTED', 'COMPLETED', 'NO_SHOW'])(
    '[APP-02] Given status %s, When 판정, Then [출근 체크]가 보인다',
    (status) => {
      expect(applicantActions(status, JOB, '2026-12-21').attendance).toBe(true);
    },
  );

  it.each<ApplicationStatus>(['APPLIED', 'REJECTED', 'CANCELED'])(
    '[APP-02] Given status %s, When 판정, Then [출근 체크]가 없다',
    (status) => {
      expect(applicantActions(status, JOB, '2026-12-21').attendance).toBe(false);
    },
  );

  it.each<ApplicationStatus>(['REJECTED', 'CANCELED'])(
    '[APP-02] Given status %s, When 판정, Then 처리 칸에 [수락] [거절] [취소]가 없다',
    (status) => {
      expect(applicantActions(status, JOB, '2026-12-01')).toEqual({
        accept: 'hidden',
        reject: false,
        cancel: false,
        attendance: false,
      });
    },
  );
});

describe('contactOf', () => {
  it('[APP-06] Given applicant.phone이 있음, When 판정, Then 그 번호다', () => {
    expect(contactOf('ACCEPTED', '010-0000-0005')).toEqual({
      kind: 'tel',
      phone: '010-0000-0005',
    });
  });

  it('[APP-06] Given status ACCEPTED이고 applicant.phone이 null, When 판정, Then "미등록"이다', () => {
    expect(contactOf('ACCEPTED', null)).toEqual({ kind: 'text', text: '미등록' });
  });

  it.each<ApplicationStatus>(['APPLIED', 'REJECTED', 'CANCELED'])(
    '[APP-06] Given status %s이고 phone이 null, When 판정, Then "-"다',
    (status) => {
      expect(contactOf(status, null)).toEqual({ kind: 'text', text: '-' });
    },
  );
});
