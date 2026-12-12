import { describe, expect, it } from 'vitest';
import { fill } from './limits';

describe('limits.fill', () => {
  it('(ID 없음) Given {FILE_MAX_MB} 같은 자리 표시가 든 문구, When fill, Then 상수 값으로 채워진다', () => {
    expect(fill('파일당 {FILE_MAX_MB}MB 이하로 올려 주세요.')).toBe(
      '파일당 5MB 이하로 올려 주세요.',
    );
  });

  it('(ID 없음) Given 1,000 이상인 값, When fill, Then 천 단위 쉼표를 넣어 채운다 (5절 문구의 숫자)', () => {
    expect(fill('일당은 {WAGE_MIN}원부터', { WAGE_MIN: 10000 })).toBe('일당은 10,000원부터');
  });
});
