import { describe, expect, it } from 'vitest';
import { formatWon } from './format';

describe('format', () => {
  it('(ID 없음) Given 금액 120000, When formatWon, Then SCREENS 4.4 예시처럼 120,000원이다', () => {
    expect(formatWon(120_000)).toBe('120,000원');
  });
});
