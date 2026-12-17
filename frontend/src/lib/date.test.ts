import { afterEach, describe, expect, it, vi } from 'vitest';
import { formatDate, formatDateTime, formatTime, todayKst, weekdayOf } from './date';

describe('todayKst', () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  it('(ID 없음) Given 시스템 시각이 UTC 15:00(한국 다음 날 00:00), When todayKst(), Then 한국 날짜를 돌려준다', () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-12-07T15:00:00Z'));

    expect(todayKst()).toBe('2026-12-08');
  });

  it('(ID 없음) Given 시스템 시각이 UTC 14:59(한국 23:59), When todayKst(), Then 한국 날짜는 아직 같은 날이다', () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-12-07T14:59:00Z'));

    expect(todayKst()).toBe('2026-12-07');
  });
});

describe('weekdayOf', () => {
  it('(ID 없음) Given KST 날짜 문자열, When weekdayOf, Then 시간대와 관계없이 요일을 돌려준다', () => {
    expect(weekdayOf('2026-12-19')).toBe('토');
    expect(weekdayOf('2026-12-20')).toBe('일');
    expect(weekdayOf('2026-12-21')).toBe('월');
  });
});

describe('날짜·일시 포맷', () => {
  it('(ID 없음) Given UTC 2026-04-30T15:30:00Z, When 날짜·일시 포맷, Then 2026-05-01, 2026-05-01 00:30이다 (SCREENS 5절 "날짜 표시")', () => {
    expect(formatDate('2026-04-30T15:30:00Z')).toBe('2026-05-01');
    expect(formatDateTime('2026-04-30T15:30:00Z')).toBe('2026-05-01 00:30');
  });

  it('(ID 없음) Given UTC 2026-12-12T08:52:00+09:00, When formatTime, Then 08:52이다', () => {
    expect(formatTime('2026-12-12T08:52:00+09:00')).toBe('08:52');
  });
});
