import { renderHook } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { beginSessionEnd, finishSessionEnd, redirectToLogin, setNavigator } from '../api/client';
import { DRAFT_KEPT_MS, readDraft, removeDrafts, saveOpenForms, trackOpenForm } from './draft';
import { useDraftCleanup } from './useDraftCleanup';

const CONTENT = { memberId: 1, requestKey: 'key-1', values: { title: '사과 수확' } };

describe('쓰던 입력 보관', () => {
  let close = () => {};

  afterEach(() => {
    close();
    vi.useRealTimers();
    vi.restoreAllMocks();
    sessionStorage.clear();
  });

  it('(ID 없음) Given 열린 폼, When 401로 이동, Then 같은 회원만 읽을 수 있게 보관하고 이동한다', () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    close = trackOpenForm('job-new', CONTENT);

    redirectToLogin();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(readDraft('job-new', 1)).toMatchObject(CONTENT);
    expect(readDraft('job-new', 2)).toBeNull();
  });

  it('(ID 없음) Given 로그아웃이나 탈퇴를 보낸 뒤, When 그 요청이 401, Then 보관하지 않고 전에 보관한 값도 지운 뒤 이동한다', () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    close = trackOpenForm('report.7', CONTENT);
    saveOpenForms();
    close();
    close = trackOpenForm('job-new', CONTENT);

    beginSessionEnd();
    redirectToLogin();
    finishSessionEnd();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(sessionStorage).toHaveLength(0);
  });

  it('(ID 없음) Given 저장소를 쓸 수 없는 브라우저, When 401로 이동하고 폼을 다시 엶, Then 오류 없이 이동하고 빈 폼이다', () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('quota', 'QuotaExceededError');
    });
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new DOMException('denied', 'SecurityError');
    });
    close = trackOpenForm('job-new', CONTENT);

    redirectToLogin();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(readDraft('job-new', 1)).toBeNull();
  });

  it('(ID 없음) Given 로그인 화면에 머무름, When 보관한 지 30분이 지남, Then 로그인하지 않아도 지운다', () => {
    vi.useFakeTimers();
    close = trackOpenForm('job-new', CONTENT);
    saveOpenForms();
    renderHook(() => useDraftCleanup(null));

    vi.advanceTimersByTime(DRAFT_KEPT_MS - 1);
    expect(sessionStorage).toHaveLength(1);
    vi.advanceTimersByTime(1);
    expect(sessionStorage).toHaveLength(0);
  });

  it('(ID 없음) Given 보관한 지 20분에 새로고침, When 10분이 더 지남, Then 새로고침한 때가 아니라 보관한 때부터 세어 지운다', () => {
    vi.useFakeTimers();
    close = trackOpenForm('job-new', CONTENT);
    saveOpenForms();
    vi.advanceTimersByTime(20 * 60 * 1000);
    renderHook(() => useDraftCleanup(null));

    vi.advanceTimersByTime(10 * 60 * 1000 - 1);
    expect(sessionStorage).toHaveLength(1);
    vi.advanceTimersByTime(1);
    expect(sessionStorage).toHaveLength(0);
  });

  it('(ID 없음) Given 보관한 뒤 다시 받지 않고 뒤로 가기로 되살아난 화면, When 30분이 지남, Then 지운다', () => {
    vi.useFakeTimers();
    const signedIn: { memberId: number | null } = { memberId: 1 };
    const { rerender } = renderHook(({ memberId }) => useDraftCleanup(memberId), {
      initialProps: signedIn,
    });
    close = trackOpenForm('job-new', CONTENT);
    saveOpenForms();
    rerender({ memberId: null });

    vi.advanceTimersByTime(DRAFT_KEPT_MS);
    expect(sessionStorage).toHaveLength(0);
  });

  it('(ID 없음) Given 두 회원의 보관과 다른 기능의 값, When 회원 1로 로그인, Then 회원 1의 보관과 다른 기능의 값만 남는다', () => {
    sessionStorage.setItem('other', '1');
    close = trackOpenForm('job-new', CONTENT);
    saveOpenForms();
    close();
    close = trackOpenForm('review.3', { ...CONTENT, memberId: 2 });
    saveOpenForms();

    renderHook(() => useDraftCleanup(1));

    expect(readDraft('job-new', 1)).toMatchObject(CONTENT);
    expect(readDraft('review.3', 2)).toBeNull();
    expect(sessionStorage.getItem('other')).toBe('1');
  });

  it('(ID 없음) Given 읽을 수 없는 보관 값, When 읽고 정리, Then 없는 것으로 보고 지운다', () => {
    sessionStorage.setItem('draft.job-new', '{"memberId":1');
    sessionStorage.setItem('draft.review.3', '{"memberId":1,"values":{}}');

    expect(readDraft('job-new', 1)).toBeNull();
    expect(readDraft('review.3', 1)).toBeNull();
    removeDrafts(() => true);

    expect(sessionStorage).toHaveLength(0);
  });
});
