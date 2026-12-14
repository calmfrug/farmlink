import { describe, expect, it } from 'vitest';
import { safeNext } from './safeNext';

describe('safeNext', () => {
  it.each([
    ['/my', '/my'],
    ['//evil.com', '/jobs'],
    ['/\\evil.com', '/jobs'],
    ['/\t/evil.com', '/jobs'],
    ['/\n/evil.com', '/jobs'],
    ['/\r/evil.com', '/jobs'],
    ['https://evil.com', '/jobs'],
    ['my', '/jobs'],
    [null, '/jobs'],
  ])(
    '(ID 없음) Given next가 %s, When safeNext, Then /my만 쓰고 나머지는 기본 경로다 (%s)',
    (next, expected) => {
      expect(safeNext(next, '/jobs')).toBe(expected);
    },
  );
});
