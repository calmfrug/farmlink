import { describe, expect, it } from 'vitest';
import { required, validate } from './validation';

const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';

describe('validation', () => {
  it.each([
    ['빈 문자열', ''],
    ['null', null],
    ['고른 값 없음(빈 배열)', []],
  ])(
    '(ID 없음) Given 필수 입력이 %s, When validation.ts로 검사, Then 5절 "모든 필수 입력" 문구다',
    (_name, value) => {
      expect(validate({ field: value }, { field: [required] })).toEqual({ field: REQUIRED });
    },
  );

  it('(ID 없음) Given 필수 입력에 값이 있음, When 검사, Then 오류가 없다', () => {
    expect(
      validate({ name: '홍길동', agree: false }, { name: [required], agree: [required] }),
    ).toEqual({});
  });
});
