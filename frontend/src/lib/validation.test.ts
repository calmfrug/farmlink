import { describe, expect, it } from 'vitest';
import { addDays, todayKst } from './date';
import {
  agreePrivacyRule,
  agreeTermsRule,
  addressRule,
  checkinCodeRule,
  codeNameRule,
  codeRule,
  dailyWageRule,
  dateRangeRule,
  descriptionRule,
  emailRule,
  endTimeRule,
  headcountRule,
  lockedUntilRule,
  minWageRule,
  nameRule,
  passwordConfirmRule,
  passwordRule,
  optionalReasonRule,
  periodRule,
  phoneRule,
  photoErrors,
  ratingRule,
  reasonRule,
  reportContentRule,
  required,
  reviewCommentRule,
  sortOrderRule,
  titleRule,
  validate,
  workDatesRule,
  availableDatesRule,
  desiredWageRule,
  introRule,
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

  it('[MEM-01] Given 비밀번호 확인, When 비밀번호와 같음·다름, Then 같으면 null이고 다르면 5절 passwordConfirm 문구다', () => {
    expect(passwordConfirmRule('farm1234', { password: 'farm1234' })).toBeNull();
    expect(passwordConfirmRule('farm1235', { password: 'farm1234' })).toBe(
      '비밀번호가 일치하지 않습니다.',
    );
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

describe('기간 규칙', () => {
  const MAX_MESSAGE = '기간은 최대 366일까지 고를 수 있습니다.';

  it('[RPT-04] Given 양 끝 포함 366일과 367일, When 기간 검사, Then 366일은 통과하고 367일은 5절 최대 기간 문구다 (PRD 6절)', () => {
    expect(periodRule('2026-01-01', '2027-01-01')).toBeNull();
    expect(periodRule('2026-01-01', '2027-01-02')).toBe(MAX_MESSAGE);
  });

  it('[RPT-04] Given from > to, When 기간 검사, Then 시작일 문구가 최대 기간 문구보다 먼저다', () => {
    expect(periodRule('2028-01-01', '2026-01-01')).toBe(RANGE_MESSAGE);
  });

  it('[RPT-04] Given 한쪽만 있음, When 기간 검사, Then 최대 기간 검사 없이 통과한다 (PRD 6절)', () => {
    expect(periodRule('2020-01-01', '')).toBeNull();
    expect(periodRule('', '2030-01-01')).toBeNull();
  });
});

const TITLE_MESSAGE = '제목은 5~100자로 입력하세요.';
const ADDRESS_MESSAGE = '주소는 200자 이하로 입력하세요.';
const DESCRIPTION_MESSAGE = '설명은 2,000자 이하로 입력하세요.';
const HEADCOUNT_MESSAGE = '모집 인원은 1~50명으로 입력하세요.';
const WAGE_MESSAGE = '일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력하세요.';
const END_TIME_MESSAGE = '종료 시간은 시작 시간보다 늦어야 합니다.';

describe('공고 입력 규칙', () => {
  it.each([
    ['4자', '사과수확'],
    ['101자', '가'.repeat(101)],
  ])('[JOB-01] Given title이 %s, When blur, Then 5절 title 문구다 (PRD 6절)', (_name, value) => {
    expect(titleRule(value)).toBe(TITLE_MESSAGE);
  });

  it.each([
    ['최소 5자', '사과 수확'],
    ['최대 100자', '가'.repeat(100)],
  ])('[JOB-01] Given title이 %s, When blur, Then 통과한다 (PRD 6절)', (_name, value) => {
    expect(titleRule(value)).toBeNull();
  });

  it('[JOB-01] Given title이 공백만, When blur, Then "모든 필수 입력"의 문구다 (PRD 6절)', () => {
    expect(titleRule('      ')).toBe(REQUIRED);
  });

  it('[JOB-01] Given address가 201자, When blur, Then 5절 address 문구이고 200자는 통과한다 (PRD 6절)', () => {
    expect(addressRule('가'.repeat(201))).toBe(ADDRESS_MESSAGE);
    expect(addressRule('가'.repeat(200))).toBeNull();
  });

  it('[JOB-01] Given description이 2001자, When blur, Then 5절 description 문구이고 2000자와 빈 값은 통과한다 (PRD 6절)', () => {
    expect(descriptionRule('가'.repeat(2001))).toBe(DESCRIPTION_MESSAGE);
    expect(descriptionRule('가'.repeat(2000))).toBeNull();
    expect(descriptionRule('')).toBeNull();
  });

  it.each([
    ['0', '0'],
    ['51', '51'],
    ['소수', '1.5'],
    ['숫자가 아님', '세명'],
  ])(
    '[JOB-01] Given headcount가 %s, When blur, Then 5절 headcount 문구다 (PRD 6절)',
    (_name, value) => {
      expect(headcountRule(value)).toBe(HEADCOUNT_MESSAGE);
    },
  );

  it.each([
    ['최소 1', '1'],
    ['최대 50', '50'],
  ])('[JOB-01] Given headcount가 %s, When blur, Then 통과한다 (PRD 6절)', (_name, value) => {
    expect(headcountRule(value)).toBeNull();
  });

  it.each([
    ['최소 미만', '9000'],
    ['최대 초과', '1001000'],
    ['1,000원 단위 아님', '120500'],
    ['숫자가 아님', '십만원'],
  ])(
    '[JOB-01] Given dailyWage가 %s, When blur, Then 5절 dailyWage 문구다 (PRD 6절)',
    (_name, value) => {
      expect(dailyWageRule(value)).toBe(WAGE_MESSAGE);
    },
  );

  it.each([
    ['최소 10,000', '10000'],
    ['최대 1,000,000', '1000000'],
    ['1,000원 배수', '121000'],
  ])('[JOB-01] Given dailyWage가 %s, When blur, Then 통과한다 (PRD 6절)', (_name, value) => {
    expect(dailyWageRule(value)).toBeNull();
  });

  it('[JOB-01] Given endTime이 startTime과 같거나 빠름, When blur, Then 5절 endTime 문구이고 늦으면 통과한다 (PRD 6절 근무 시간)', () => {
    expect(endTimeRule('08:00', { startTime: '08:00' })).toBe(END_TIME_MESSAGE);
    expect(endTimeRule('07:30', { startTime: '08:00' })).toBe(END_TIME_MESSAGE);
    expect(endTimeRule('17:00', { startTime: '08:00' })).toBeNull();
  });

  it('[JOB-01] (E-08) Given 작업일 0개와 15개, When 검사, Then 5절 workDates의 0개·최대 초과 문구이고 1개와 14개는 통과한다', () => {
    const dates = (count: number) =>
      Array.from({ length: count }, (_, index) => `2099-01-${String(index + 1).padStart(2, '0')}`);
    expect(workDatesRule([])).toBe('작업일을 1일 이상 고르세요.');
    expect(workDatesRule(dates(15))).toBe('작업일은 최대 14일까지 고르세요.');
    expect(workDatesRule(dates(1))).toBeNull();
    expect(workDatesRule(dates(14))).toBeNull();
  });
});

const PHOTO_MESSAGES = {
  format: 'jpg, jpeg, png 파일을 고르세요(확장자 대소문자 무관).',
  size: '파일당 5MB 이하로 올려 주세요.',
  count: '사진은 공고당 5장까지입니다.',
  name: '파일 이름은 255자 이하로 바꿔 올려 주세요.',
} as const;

function photo(name: string, bytes = 10): File {
  return new File([new Uint8Array(bytes)], name, { type: 'image/jpeg' });
}

describe('사진 규칙', () => {
  it('[JOB-02] Given 형식·크기·이름이 맞지 않는 파일, When 고를 때 검사, Then 파일마다 5절 사진 문구이고 대문자 확장자와 5MB는 통과한다 (PRD 6절)', () => {
    const files = [
      photo('farm.gif'),
      photo('big.jpg', 5 * 1024 * 1024 + 1),
      photo(`${'a'.repeat(252)}.png`),
      photo('ORCHARD.JPEG', 5 * 1024 * 1024),
    ];
    expect(photoErrors(files, 0)).toEqual([
      PHOTO_MESSAGES.format,
      PHOTO_MESSAGES.size,
      PHOTO_MESSAGES.name,
      null,
    ]);
  });

  it('[JOB-02] Given 이미 3장이 있고 통과하는 파일 3장과 형식이 틀린 파일, When 고를 때 검사, Then 한도를 넘친 세 번째 통과 파일만 장수 문구다 (PRD 6절)', () => {
    const files = [photo('a.jpg'), photo('b.txt'), photo('c.png'), photo('d.jpg')];
    expect(photoErrors(files, 3)).toEqual([
      null,
      PHOTO_MESSAGES.format,
      null,
      PHOTO_MESSAGES.count,
    ]);
  });
});

const REASON_MESSAGE = '사유는 2~500자로 입력하세요.';

describe('사유 규칙', () => {
  it.each([
    ['빈 문자열', '', REQUIRED],
    ['공백만', '   ', REQUIRED],
    ['1자', '가', REASON_MESSAGE],
    ['501자', '가'.repeat(501), REASON_MESSAGE],
    ['2자', '가나', null],
    ['500자', '가'.repeat(500), null],
    ['앞뒤 공백을 세어 2자', ' 가', null],
  ])(
    '[JOB-05] Given 필수 처리 사유가 %s, When 검사, Then 5절 처리 사유 문구다 (PRD 6절 처리 사유)',
    (_case, value, expected) => {
      expect(reasonRule(value)).toBe(expected);
    },
  );

  it.each([
    ['빈 문자열', '', null],
    ['공백만', '   ', REQUIRED],
    ['1자', '가', REASON_MESSAGE],
    ['501자', '가'.repeat(501), REASON_MESSAGE],
    ['2자', '가나', null],
  ])(
    '[APP-02] Given 선택 사유가 %s, When 검사, Then 입력했을 때만 처리 사유 규칙을 적용한다 (5절 지원 취소·거절 reason)',
    (_case, value, expected) => {
      expect(optionalReasonRule(value)).toBe(expected);
    },
  );
});

describe('관리자 회원 규칙', () => {
  it.each([
    ['1자', '가'],
    ['501자', '가'.repeat(501)],
  ])(
    '[MEM-07] Given 등록 reason이 PRD 6절 처리 사유 길이 밖(%s), When blur, Then 5절 reason 문구다',
    (_case, value) => {
      expect(reasonRule(value)).toBe(REASON_MESSAGE);
    },
  );

  it('[GRD-03] Given lockedUntil이 오늘 이하, When 검사, Then 5절 lockedUntil 문구이고 다음 날은 통과한다 (PRD 6절 날짜 규칙, 10절 D5)', () => {
    const today = todayKst();
    const message = '만료일은 오늘 다음 날 이후로 고르세요.';

    expect(lockedUntilRule(today)).toBe(message);
    expect(lockedUntilRule(addDays(today, -1))).toBe(message);
    expect(lockedUntilRule(addDays(today, 1))).toBeNull();
  });

  it.each([
    ['소문자', 'seoul'],
    ['한글', '서울'],
    ['21자', 'A'.repeat(21)],
    ['공백 포함', 'A B'],
  ])(
    '[ADM-01] Given code가 5절 code 규칙 위반(%s), When blur, Then 5절 code 문구다',
    (_case, value) => {
      expect(codeRule(value)).toBe('코드는 영문 대문자, 숫자, _로 20자 이하로 입력하세요.');
    },
  );

  it.each(['A', 'REGION_11', 'A'.repeat(20)])(
    '[ADM-01] Given code가 %s, When blur, Then 통과한다',
    (value) => {
      expect(codeRule(value)).toBeNull();
    },
  );

  it('[ADM-01] Given code가 비어 있음, When blur, Then 필수 문구다', () => {
    expect(codeRule('')).toBe(REQUIRED);
  });

  it.each([['51자', '가'.repeat(51)]])(
    '[ADM-01] Given codeName이 PRD 6절 길이 밖(%s), When blur, Then 5절 codeName 문구다',
    (_case, value) => {
      expect(codeNameRule(value)).toBe('코드 이름은 1~50자로 입력하세요.');
    },
  );

  it('[ADM-01] Given codeName이 공백만 또는 1자와 50자, When blur, Then 공백만 필수 문구이고 나머지는 통과한다', () => {
    expect(codeNameRule('   ')).toBe(REQUIRED);
    expect(codeNameRule('가')).toBeNull();
    expect(codeNameRule('가'.repeat(50))).toBeNull();
  });

  it.each(['-1', '1.5', 'abc', '2147483648'])(
    '[ADM-01] Given sortOrder가 %s, When blur, Then "0 이상의 숫자만 입력하세요."다',
    (value) => {
      expect(sortOrderRule(value)).toBe('0 이상의 숫자만 입력하세요.');
    },
  );

  it('[ADM-01] Given sortOrder가 0, 10, 빈 값, When blur, Then 0과 10은 통과하고 빈 값은 필수 문구다', () => {
    expect(sortOrderRule('0')).toBeNull();
    expect(sortOrderRule('10')).toBeNull();
    expect(sortOrderRule('')).toBe(REQUIRED);
  });
});

describe('평가 입력 규칙', () => {
  it.each([0, 6, 2.5, Number.NaN])(
    '[REV-01] Given rating이 %s, When ratingRule, Then "별점을 고르세요."다',
    (value) => {
      expect(ratingRule(value)).toBe('별점을 고르세요.');
    },
  );

  it.each([1, 3, 5])('[REV-01] Given rating이 %s, When ratingRule, Then 통과한다', (value) => {
    expect(ratingRule(value)).toBeNull();
  });

  it('[REV-01] Given comment가 PRD 6절 최대 길이(500자) 초과, When reviewCommentRule, Then 5절 평가 comment 문구다. 최대 길이는 통과한다', () => {
    expect(reviewCommentRule('가'.repeat(501))).toBe('평가 내용은 500자 이하로 입력하세요.');
    expect(reviewCommentRule('가'.repeat(500))).toBeNull();
    expect(reviewCommentRule('')).toBeNull();
  });
});

describe('신고 입력 규칙', () => {
  const MESSAGE = '신고 내용은 10~1,000자로 입력하세요.';

  it.each([
    ['빈 문자열', '', REQUIRED],
    ['공백만', '   ', REQUIRED],
    ['9자', '가'.repeat(9), MESSAGE],
    ['1001자', '가'.repeat(1001), MESSAGE],
    ['10자', '가'.repeat(10), null],
    ['1000자', '가'.repeat(1000), null],
  ])(
    '[RPT-01] Given 신고 content가 %s, When 검사, Then 5절 신고 content 문구다 (PRD 6절 신고 content)',
    (_case, value, expected) => {
      expect(reportContentRule(value)).toBe(expected);
    },
  );
});

describe('현장 확인 코드 규칙', () => {
  const MESSAGE = '현장 확인 코드는 숫자 6자리로 입력하세요.';

  it.each([
    ['빈 문자열(선택)', '', null],
    ['숫자 6자리', '482913', null],
    ['숫자 5자리', '48291', MESSAGE],
    ['숫자 7자리', '4829131', MESSAGE],
    ['숫자가 아닌 문자', '48291a', MESSAGE],
  ])(
    '[APP-04] (E-20) Given code가 %s, When 검사, Then 5절 code 문구다',
    (_case, value, expected) => {
      expect(checkinCodeRule(value)).toBe(expected);
    },
  );
});

describe('구직 글 규칙', () => {
  it('[SEK-01] Given 희망 일당, When 검사, Then 범위와 단위를 벗어나면 5절 desiredWage 문구다', () => {
    const message = '희망 일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력해 주세요.';
    expect(desiredWageRule('10500')).toBe(message);
    expect(desiredWageRule('9000')).toBe(message);
    expect(desiredWageRule('1001000')).toBe(message);
    expect(desiredWageRule('10000')).toBeNull();
    expect(desiredWageRule('1000000')).toBeNull();
  });

  it('[SEK-01] Given 날짜 개수, When 검사, Then 0개와 15개는 5절 availableDates 문구다', () => {
    const dates = (count: number) =>
      Array.from({ length: count }, (_, index) => `2099-01-${String(index + 1).padStart(2, '0')}`);
    expect(availableDatesRule([])).toBe('일할 수 있는 날을 1일 이상 골라 주세요.');
    expect(availableDatesRule(dates(15))).toBe('일할 수 있는 날은 최대 14일까지 골라 주세요.');
    expect(availableDatesRule(dates(14))).toBeNull();
  });

  it('[SEK-01] Given 소개 길이, When 검사, Then 1001자부터 5절 intro 문구고 빈 값은 통과한다', () => {
    expect(introRule('가'.repeat(1001))).toBe('소개는 1,000자 이하로 입력해 주세요.');
    expect(introRule('가'.repeat(1000))).toBeNull();
    expect(introRule('')).toBeNull();
  });
});
