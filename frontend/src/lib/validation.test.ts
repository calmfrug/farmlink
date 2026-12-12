import { describe, expect, it } from 'vitest';
import {
  agreePrivacyRule,
  agreeTermsRule,
  dateRangeRule,
  emailRule,
  minWageRule,
  nameRule,
  passwordRule,
  phoneRule,
  required,
  validate,
} from './validation';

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

const EMAIL_MESSAGE = '이메일 형식이 맞지 않습니다. name@example.com처럼 100자 이하로 입력하세요.';
const PASSWORD_MESSAGE =
  '비밀번호는 8~64자이고 영문과 숫자를 모두 넣어야 합니다. 공백과 한글 없이 영문, 숫자, 특수문자로 입력하세요.';
const NAME_MESSAGE = '이름은 2~20자로 입력하세요.';
const PHONE_MESSAGE = '연락처 형식이 맞지 않습니다. 010-0000-0000처럼 입력하세요.';

describe('회원 입력 규칙', () => {
  it.each([
    ['@가 없음', 'farmer.example.com'],
    ['공백이 있음', 'farm er@example.com'],
    ['ASCII 밖 문자', '농부@example.com'],
    ['100자 초과', `${'a'.repeat(89)}@example.com`],
  ])('[MEM-01] Given email이 %s, When blur, Then 5절 email 문구다', (_name, value) => {
    expect(emailRule(value)).toBe(EMAIL_MESSAGE);
  });

  it('[MEM-01] Given email이 100자이고 앞뒤 공백이 있음, When blur, Then 통과한다 (PRD 6절 앞뒤 공백 정규화)', () => {
    expect(emailRule(` ${'a'.repeat(88)}@example.com `)).toBeNull();
  });

  it.each([
    ['7자', 'farm123'],
    ['65자', `a1${'b'.repeat(63)}`],
    ['숫자 없음', 'farmerabc'],
    ['영문 없음', '12345678'],
    ['공백 포함', 'farm 1234'],
    ['한글 포함', 'farm1234농'],
  ])(
    '[MEM-01] Given password가 %s, When blur, Then 5절 password 문구다 (PRD 6절)',
    (_name, value) => {
      expect(passwordRule(value)).toBe(PASSWORD_MESSAGE);
    },
  );

  it.each([
    ['최소 8자', 'farm1234'],
    ['최대 64자', `a1${'b'.repeat(62)}`],
    ['특수문자 포함', 'farm!234'],
  ])('[MEM-01] Given password가 %s, When blur, Then 통과한다 (PRD 6절)', (_name, value) => {
    expect(passwordRule(value)).toBeNull();
  });

  it.each([
    ['1자', '김'],
    ['21자', '가'.repeat(21)],
  ])('[MEM-01] Given name이 %s, When blur, Then 5절 name 문구다 (PRD 6절)', (_name, value) => {
    expect(nameRule(value)).toBe(NAME_MESSAGE);
  });

  it.each([
    ['최소 2자', '김농'],
    ['최대 20자', '가'.repeat(20)],
  ])('[MEM-01] Given name이 %s, When blur, Then 통과한다 (PRD 6절)', (_name, value) => {
    expect(nameRule(value)).toBeNull();
  });

  it('[MEM-01] Given name이 공백만, When blur, Then "모든 필수 입력"의 문구다 (PRD 6절, D157)', () => {
    expect(nameRule('   ')).toBe(REQUIRED);
  });

  it.each([
    ['하이픈 없음', '01012345678'],
    ['011 번호', '011-1234-5678'],
    ['자리 수 부족', '010-123-5678'],
    ['뒤에 글자가 더 있음', '010-1234-56789'],
  ])('[MEM-01] Given phone이 %s, When blur, Then 5절 phone 문구다', (_name, value) => {
    expect(phoneRule(value)).toBe(PHONE_MESSAGE);
  });

  it('[MEM-01] Given phone이 010-0000-0000 형식, When blur, Then 통과한다', () => {
    expect(phoneRule('010-1234-5678')).toBeNull();
  });

  it('[MEM-10] Given 동의 체크박스가 해제, When 검사, Then 5절 agreeTerms·agreePrivacy 문구이고 체크하면 통과한다', () => {
    expect(agreeTermsRule(false)).toBe('이용약관에 동의해야 가입할 수 있습니다.');
    expect(agreePrivacyRule(false)).toBe('개인정보 수집·이용에 동의해야 가입할 수 있습니다.');
    expect(agreeTermsRule(true)).toBeNull();
    expect(agreePrivacyRule(true)).toBeNull();
  });
});

const MIN_WAGE_MESSAGE = '0 이상의 숫자만 입력하세요.';
const RANGE_MESSAGE = '시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.';

describe('공고 검색 입력 규칙', () => {
  it.each([
    ['음수', '-1'],
    ['소수', '1.5'],
    ['숫자가 아님', '만원'],
  ])('[JOB-03] Given minWage가 %s, When blur, Then 5절 minWage 문구다', (_name, value) => {
    expect(minWageRule(value)).toBe(MIN_WAGE_MESSAGE);
  });

  it.each([
    ['비어 있음(선택 입력)', ''],
    ['0', '0'],
    ['양의 정수', '120000'],
  ])('[JOB-03] Given minWage가 %s, When blur, Then 통과한다', (_name, value) => {
    expect(minWageRule(value)).toBeNull();
  });

  it('[JOB-03] Given dateFrom > dateTo, When 기간 검사, Then 5절 기간 문구이고 같거나 한쪽이 비면 통과한다', () => {
    expect(dateRangeRule('2026-12-10', '2026-12-09')).toBe(RANGE_MESSAGE);
    expect(dateRangeRule('2026-12-10', '2026-12-10')).toBeNull();
    expect(dateRangeRule('2026-12-10', '')).toBeNull();
    expect(dateRangeRule('', '2026-12-09')).toBeNull();
  });
});
