import { describe, expect, it } from 'vitest';
import type { Me } from '../../auth/AuthContext';
import { answerAction, askBox, type QuestionTarget } from './questionActions';

const POSTER_ID = 12;
const WORKER: Me = { id: 2, name: '이일꾼', memberType: 'USER', status: 'ACTIVE' };
const OWNER: Me = { id: POSTER_ID, name: '김농부', memberType: 'USER', status: 'ACTIVE' };
const ADMIN: Me = { id: 99, name: '관리자', memberType: 'ADMIN', status: 'ACTIVE' };

function job(status: QuestionTarget['status'] = 'OPEN'): QuestionTarget {
  return {
    status,
    poster: { id: POSTER_ID, name: '김농부', gradeCode: 'GOOD', completedCount: 3 },
  };
}

describe('askBox', () => {
  it('[JOB-06] Given USER이고 다른 회원의 OPEN 공고, When 판정, Then 입력란과 [문의 등록]이다', () => {
    expect(askBox(job(), WORKER)).toBe('form');
  });

  it('[JOB-06] Given 비로그인, When 판정, Then 로그인 링크다', () => {
    expect(askBox(job(), null)).toBe('login');
  });

  it.each([
    ['본인 공고', job(), OWNER],
    ['CLOSED 공고', job('CLOSED'), WORKER],
    ['ADMIN', job(), ADMIN],
  ])('[JOB-06] Given %s, When 판정, Then 입력란이 없다', (_name, target, me) => {
    expect(askBox(target, me)).toBe('none');
  });
});

describe('answerAction', () => {
  it('[JOB-07] Given poster.id가 내 id, When 판정, Then answer가 없으면 [답변], 있으면 [답변 수정]이다', () => {
    expect(answerAction(job(), OWNER, false)).toBe('answer');
    expect(answerAction(job(), OWNER, true)).toBe('edit');
  });

  it('[JOB-07] Given 공고가 OPEN이 아니어도 구인자, When 판정, Then 답변할 수 있다', () => {
    expect(answerAction(job('CLOSED'), OWNER, false)).toBe('answer');
  });

  it.each([
    ['다른 회원', WORKER],
    ['ADMIN', ADMIN],
    ['비로그인', null],
  ])('[JOB-07] Given %s, When 판정, Then 답변 동작이 없다', (_name, me) => {
    expect(answerAction(job(), me, false)).toBe('none');
    expect(answerAction(job(), me, true)).toBe('none');
  });
});
