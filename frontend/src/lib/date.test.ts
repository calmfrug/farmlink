import { afterEach, describe, expect, it, vi } from 'vitest';
import { todayKst } from './date';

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
