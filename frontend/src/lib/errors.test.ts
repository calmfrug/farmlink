import { describe, expect, it } from 'vitest';
import { ApiError, type ErrorCode } from '../api/client';
import { errorView, type ErrorDisplay } from './errors';

const SERVER_MESSAGE = '서버가 보낸 개발자용 문구';
const GENERIC = '일시적인 오류입니다. 잠시 후 다시 시도해 주세요.';

function apiError(status: number, code: ErrorCode | null, fieldErrors = [] as const) {
  return new ApiError({ status, code, message: SERVER_MESSAGE, fieldErrors });
}

const TABLE: [number, ErrorCode, string, ErrorDisplay][] = [
  [400, 'INVALID_INPUT', '입력값을 확인해 주세요.', 'toast'],
  [401, 'UNAUTHORIZED', '로그인이 필요하거나 시간이 지나 로그아웃되었습니다.', 'redirect'],
  [403, 'FORBIDDEN', '접근 권한이 없습니다.', 'toast'],
  [403, 'CSRF_INVALID', GENERIC, 'toast'],
  [403, 'ACCOUNT_SUSPENDED', '정지된 계정입니다. 관리자에게 문의해 주세요.', 'form'],
  [404, 'NOT_FOUND', '요청하신 내용을 찾을 수 없습니다.', 'toast'],
  [405, 'METHOD_NOT_ALLOWED', GENERIC, 'toast'],
  [409, 'INVALID_STATE', '현재 상태에서는 처리할 수 없습니다. 화면을 새로 불러왔습니다.', 'toast'],
  [409, 'HEADCOUNT_FULL', '모집 인원이 마감되었습니다.', 'toast'],
  [409, 'SCHEDULE_CONFLICT', '이미 수락된 다른 근무와 날짜가 겹칩니다.', 'toast'],
  [409, 'DUPLICATE', '이미 처리된 요청입니다. 화면을 새로 불러왔습니다.', 'toast'],
  [
    409,
    'BLOCKED',
    '차단 관계인 회원의 공고에는 지원할 수 없습니다. 다른 공고를 찾아보세요.',
    'toast',
  ],
  [
    409,
    'WITHDRAW_BLOCKED',
    '진행 중인 공고, 근무, 미지급 정산이 있어 탈퇴할 수 없습니다. 아래 화면에서 정리한 뒤 다시 시도하세요.',
    'form',
  ],
  [409, 'REVIEW_WINDOW_CLOSED', '평가 가능 기간이 지났습니다.', 'form'],
  [409, 'TOO_MANY_ROWS', '엑셀로 받을 수 있는 행 수를 넘었습니다. 조건을 좁혀 주세요.', 'toast'],
  [
    409,
    'CONFLICT_RETRY',
    '다른 요청과 겹쳐 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.',
    'toast',
  ],
  [413, 'PAYLOAD_TOO_LARGE', '파일이 너무 큽니다. 5MB 이하로 올려 주세요.', 'field'],
  [415, 'UNSUPPORTED_MEDIA_TYPE', GENERIC, 'toast'],
  [
    400,
    'FILE_INVALID',
    '올리지 못한 사진입니다. jpg, jpeg, png 형식인지, 파일 이름이 255자 이하인지, 공고당 5장을 넘지 않았는지 확인하세요.',
    'field',
  ],
  [423, 'LOGIN_LOCKED', '로그인 실패가 많아 잠겼습니다. 10분 뒤 다시 시도해 주세요.', 'form'],
  [500, 'INTERNAL_ERROR', GENERIC, 'toast'],
  [
    503,
    'SERVICE_UNAVAILABLE',
    '서비스를 잠시 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.',
    'toast',
  ],
];

describe('errorView', () => {
  it.each(TABLE)(
    '(ID 없음) Given %i %s, When 버튼 동작의 오류 문구를 조회하면, Then 3절 표의 문구 "%s"이고 화면 동작은 %s다',
    (status, code, message, display) => {
      const view = errorView(apiError(status, code), 'action');

      expect(view).toMatchObject({ message, display });
      expect(view.message).not.toBe(SERVER_MESSAGE);
    },
  );

  it('(ID 없음) Given 5xx·네트워크 오류(code 없음), When 문구를 조회하면, Then 3절 5xx 행의 문구다', () => {
    expect(errorView(apiError(0, null), 'action')).toMatchObject({
      message: GENERIC,
      display: 'toast',
    });
  });

  it('(ID 없음) Given ApiError가 아닌 오류, When 문구를 조회하면, Then 3절 5xx 행의 문구다', () => {
    expect(errorView(new Error('boom'), 'action').message).toBe(GENERIC);
  });

  it.each<[number, ErrorCode | null, ErrorDisplay]>([
    [500, 'INTERNAL_ERROR', 'area'],
    [0, null, 'area'],
    [403, 'FORBIDDEN', 'forbidden'],
    [404, 'NOT_FOUND', 'notFound'],
  ])(
    '(ID 없음) Given 조회 중 %i %s, When 화면 동작을 조회하면, Then %s다',
    (status, code, display) => {
      expect(errorView(apiError(status, code), 'query').display).toBe(display);
    },
  );

  it('(ID 없음) Given 폼 제출이 INVALID_INPUT이고 fieldErrors가 있음, When 조회하면, Then 필드 표시이고 fieldErrors[].message를 그대로 준다', () => {
    const fieldErrors = [{ field: 'title', message: '제목은 2~100자로 입력하세요.' }];
    const error = new ApiError({
      status: 400,
      code: 'INVALID_INPUT',
      message: SERVER_MESSAGE,
      fieldErrors,
    });

    expect(errorView(error, 'form')).toEqual({
      message: '입력값을 확인해 주세요.',
      display: 'field',
      fieldErrors,
    });
  });

  it('(ID 없음) Given 폼 제출이 INVALID_INPUT이고 fieldErrors가 비었음, When 조회하면, Then 폼 상단 오류 박스다', () => {
    expect(errorView(apiError(400, 'INVALID_INPUT'), 'form')).toMatchObject({
      message: '입력값을 확인해 주세요.',
      display: 'form',
    });
  });

  it('(ID 없음) Given DUPLICATE에 field가 있음, When 조회하면, Then 그 필드 아래에 서버 fieldErrors[].message다', () => {
    const fieldErrors = [{ field: 'email', message: '이미 가입한 이메일입니다.' }];
    const error = new ApiError({
      status: 409,
      code: 'DUPLICATE',
      message: SERVER_MESSAGE,
      fieldErrors,
    });

    expect(errorView(error, 'form')).toMatchObject({ display: 'field', fieldErrors });
  });
});
