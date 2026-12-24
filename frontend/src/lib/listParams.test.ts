import { describe, expect, it } from 'vitest';
import { ApiError } from '../api/client';
import {
  changeFilters,
  codeValuesOf,
  parseListQuery,
  serverDateErrors,
  toApiRequest,
  type ListSchema,
} from './listParams';

const SCHEMA: ListSchema = {
  fields: {
    sort: { kind: 'oneOf', values: ['latest', 'wageDesc', 'workDateAsc'] },
    dateFrom: { kind: 'date' },
    dateTo: { kind: 'date' },
    minWage: { kind: 'nonNegativeInt' },
  },
  ranges: [['dateFrom', 'dateTo']],
};

function parse(search: string) {
  return parseListQuery(new URLSearchParams(search), SCHEMA);
}

describe('listParams', () => {
  it.each([
    ['page=abc', { page: 1, values: {} }],
    ['page=0', { page: 1, values: {} }],
    ['sort=priceAsc', { page: 1, values: {} }],
    ['dateFrom=2026-13-01', { page: 1, values: {} }],
    ['dateFrom=2026-02-30&page=2', { page: 2, values: {} }],
    ['dateFrom=12/07', { page: 1, values: {} }],
    ['minWage=-1', { page: 1, values: {} }],
    ['minWage=1.5', { page: 1, values: {} }],
    ['minWage=99999999999', { page: 1, values: {} }],
    ['minWage=100000', { page: 1, values: { minWage: '100000' } }],
    [
      'page=2&sort=wageDesc&dateFrom=2026-12-07',
      {
        page: 2,
        values: { sort: 'wageDesc', dateFrom: '2026-12-07' },
      },
    ],
  ])(
    '(ID 없음) Given URL %s, When listParams 해석, Then 허용 밖 키는 무시하고 기본값이며 오류를 내지 않는다',
    (search, expected) => {
      expect(parse(search)).toEqual(expected);
    },
  );

  it('(ID 없음) Given URL page=3, When API 파라미터로 변환, Then page=2이고 size는 보내지 않는다', () => {
    const request = toApiRequest(parse('page=3&size=50&sort=latest'), SCHEMA);

    expect(request.kind).toBe('ready');
    expect(request.kind === 'ready' && Object.fromEntries(request.params)).toEqual({
      page: '2',
      sort: 'latest',
    });
  });

  it.each([
    ['정렬', { sort: 'wageDesc' }],
    ['필터', { dateFrom: '2026-12-10' }],
    ['필터 지움', { sort: null }],
  ])('(ID 없음) Given page=3, When %s을 바꿈, Then page가 1이 된다', (_name, changes) => {
    const next = changeFilters(new URLSearchParams('page=3&sort=latest'), changes);

    expect(parseListQuery(next, SCHEMA).page).toBe(1);
  });

  it('(ID 없음) Given 시작일 > 종료일, When 기간 검사, Then 요청하지 않고 5절 기간 문구를 돌려준다', () => {
    const request = toApiRequest(parse('dateFrom=2026-12-10&dateTo=2026-12-09'), SCHEMA);

    expect(request).toEqual({
      kind: 'invalidRange',
      field: 'dateTo',
      message: '시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.',
    });
  });

  it('[RPT-04] Given 최대 기간을 검사하는 스키마, When 366일과 367일, Then 366일은 ready이고 367일은 요청하지 않고 5절 최대 기간 문구다', () => {
    const limited: ListSchema = { ...SCHEMA, limitsPeriod: true };

    expect(toApiRequest(parse('dateFrom=2026-01-01&dateTo=2027-01-01'), limited).kind).toBe(
      'ready',
    );
    expect(toApiRequest(parse('dateFrom=2026-01-01&dateTo=2027-01-02'), limited)).toEqual({
      kind: 'invalidRange',
      field: 'dateTo',
      message: '기간은 최대 366일까지 고를 수 있습니다.',
    });
    expect(toApiRequest(parse('dateFrom=2026-01-01&dateTo=2027-01-02'), SCHEMA).kind).toBe('ready');
  });

  it('(ID 없음) Given text 규칙에 max 2, When 공백을 지우고 3자인 값, Then 그 키를 무시한다', () => {
    const schema: ListSchema = { fields: { keyword: { kind: 'text', max: 2 } } };

    expect(parseListQuery(new URLSearchParams('keyword=%20ab%20'), schema).values).toEqual({
      keyword: 'ab',
    });
    expect(parseListQuery(new URLSearchParams('keyword=abc'), schema).values).toEqual({});
  });

  it('(ID 없음) Given text 규칙에 max 50, When NBSP를 앞에 붙인 50자 값, Then trim한 값을 담고 API 요청에도 그 값을 보낸다', () => {
    const schema: ListSchema = { fields: { keyword: { kind: 'text', max: 50 } } };
    const keyword = '가'.repeat(50);

    const query = parseListQuery(new URLSearchParams(`keyword=%C2%A0${keyword}`), schema);

    expect(query.values).toEqual({ keyword });
    const request = toApiRequest(query, schema);
    expect(request.kind === 'ready' && request.params.get('keyword')).toBe(keyword);
    expect(parseListQuery(new URLSearchParams('keyword=%C2%A0'), schema).values).toEqual({});
  });

  it.each([
    ['regionCode=47', '47'],
    ['regionCode=47,11', '11,47'],
    ['regionCode=99,47,47', '47'],
    ['regionCode=99', undefined],
    ['regionCode=', undefined],
  ])(
    '(ID 없음) Given URL %s와 anyOf 규칙, When 해석, Then 목록 안의 코드만 목록 순서로 남는다',
    (search, expected) => {
      const schema: ListSchema = {
        fields: { regionCode: { kind: 'anyOf', values: ['11', '47'] } },
      };

      expect(parseListQuery(new URLSearchParams(search), schema).values.regionCode).toBe(expected);
    },
  );

  it('(ID 없음) Given INVALID_INPUT의 dateFrom 오류, When 날짜 오류를 뽑음, Then dateFrom 문구만 돌려주고 다른 오류는 빈 객체다', () => {
    const invalid = new ApiError({
      status: 400,
      code: 'INVALID_INPUT',
      message: '입력값을 확인해 주세요.',
      fieldErrors: [
        { field: 'dateFrom', message: '선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.' },
        { field: 'minWage', message: '0 이상의 숫자만 입력하세요.' },
      ],
    });

    expect(serverDateErrors(invalid)).toEqual({
      dateFrom: '선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.',
    });
    expect(
      serverDateErrors(
        new ApiError({ status: 500, code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
      ),
    ).toEqual({});
  });

  it('(ID 없음) Given 코드 목록을 받지 못함, When URL의 코드 값을 해석, Then 검사하지 않고 그대로 쓰며 빈 값과 겹친 값만 버린다', () => {
    const schema: ListSchema = {
      fields: {
        regionCode: { kind: 'anyOf', values: codeValuesOf(null) },
        cropCode: { kind: 'anyOf', values: codeValuesOf(null) },
        reasonType: { kind: 'oneOf', values: codeValuesOf(null) },
        status: { kind: 'oneOf', values: codeValuesOf(null) },
      },
    };
    const search = new URLSearchParams('regionCode=47,,46,47&cropCode=,&reasonType=R1&status=');

    expect(parseListQuery(search, schema).values).toEqual({
      regionCode: '47,46',
      reasonType: 'R1',
    });
  });
});
