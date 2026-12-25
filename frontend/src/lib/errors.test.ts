import { describe, expect, it } from 'vitest';
import { ApiError, type ErrorCode } from '../api/client';
import { errorView, type ErrorDisplay } from './errors';

const SERVER_MESSAGE = '서버가 보낸 개발자용 문구';
const GENERIC = '잠시 문제가 생겼어요. 다시 시도해 주세요.';

function apiError(status: number, code: ErrorCode | null, fieldErrors = [] as const) {
  return new ApiError({ status, code, message: SERVER_MESSAGE, fieldErrors });
}

const TABLE: [number, ErrorCode, string, ErrorDisplay][] = [
  [400, 'INVALID_INPUT', '입력값을 확인해 주세요.', 'toast'],
  [401, 'UNAUTHORIZED', '로그인이 필요하거나 시간이 지나 로그아웃됐어요.', 'redirect'],
  [401, 'OTP_REQUIRED', '인증 앱에 표시된 6자리 번호를 입력해 주세요.', 'form'],
  [403, 'FORBIDDEN', '접근 권한이 없어요', 'toast'],
  [403, 'OTP_SETUP_REQUIRED', '인증 앱을 등록한 뒤 이용할 수 있어요.', 'toast'],
  [403, 'CSRF_INVALID', GENERIC, 'toast'],
  [403, 'ACCOUNT_SUSPENDED', '정지된 계정이에요. 관리자에게 문의해 주세요.', 'form'],
  [
    403,
    'TEMPORARY_PASSWORD_EXPIRED',
    '임시 비밀번호가 만료됐어요. 비밀번호 재설정을 다시 요청해 주세요.',
    'form',
  ],
  [403, 'PASSWORD_CHANGE_REQUIRED', '비밀번호를 바꾼 뒤 이용할 수 있어요.', 'toast'],
  [404, 'NOT_FOUND', '요청한 내용을 찾을 수 없어요', 'toast'],
  [405, 'METHOD_NOT_ALLOWED', GENERIC, 'toast'],
  [409, 'INVALID_STATE', '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.', 'toast'],
  [409, 'HEADCOUNT_FULL', '모집 인원이 마감됐어요', 'toast'],
  [409, 'SCHEDULE_CONFLICT', '이미 수락된 다른 근무와 날짜가 겹쳐요', 'toast'],
  [409, 'DUPLICATE', '이미 처리된 요청이에요. 화면을 새로 불러왔어요.', 'toast'],
  [409, 'BLOCKED', '차단 관계인 회원의 공고에는 지원할 수 없어요.', 'toast'],
  [
    409,
    'WITHDRAW_BLOCKED',
    '진행 중인 공고, 근무, 지급하지 않은 정산이 있어 탈퇴할 수 없어요. 아래 화면에서 먼저 정리해 주세요.',
    'form',
  ],
  [409, 'REVIEW_WINDOW_CLOSED', '평가 가능 기간이 지났어요.', 'form'],
  [
    409,
    'ACCEPT_CANCEL_LIMIT',
    '이 공고에서 수락을 여러 번 취소해 지금은 더 취소할 수 없어요. 출근하지 않은 작업자는 노쇼로 처리해 주세요.',
    'toast',
  ],
  [
    409,
    'ATTENDANCE_UNCHECKED',
    '출근을 처리하지 않은 근무가 있어 취소할 수 없어요. 출근으로 처리한 뒤 취소해 주세요. 노쇼로 처리하면 이의 기한까지 취소할 수 없어요.',
    'toast',
  ],
  [
    409,
    'ATTENDANCE_AWAITING_POSTER',
    '구인자가 지난 근무의 출근을 아직 처리하지 않아 취소할 수 없어요. 처리된 뒤에 취소해 주세요.',
    'toast',
  ],
  [
    409,
    'PHOTO_QUOTA',
    '사진 용량을 다 썼어요. 모집 중인 공고의 사진을 지운 뒤 다시 올려 주세요.',
    'toast',
  ],
  [409, 'TOO_MANY_ROWS', '엑셀로 받을 수 있는 행 수를 넘었어요. 조건을 좁혀 주세요.', 'toast'],
  [
    409,
    'CONFLICT_RETRY',
    '다른 요청과 겹쳐 처리하지 못했어요. 잠시 후 다시 시도해 주세요.',
    'toast',
  ],
  [413, 'PAYLOAD_TOO_LARGE', '파일이 너무 커요. 5MB 이하로 올려 주세요.', 'field'],
  [415, 'UNSUPPORTED_MEDIA_TYPE', GENERIC, 'toast'],
  [
    400,
    'FILE_INVALID',
    '올리지 못한 사진이에요. jpg, jpeg, png 형식인지, 파일 이름이 255자 이하인지, 공고당 5장을 넘지 않았는지 확인해 주세요.',
    'field',
  ],
  [423, 'LOGIN_LOCKED', '로그인 실패가 많아 잠겼어요. 10분 뒤 다시 시도해 주세요.', 'form'],
  [
    423,
    'PASSWORD_LOCKED',
    '현재 비밀번호를 여러 번 틀려 잠겼어요. 10분 뒤 다시 시도해 주세요.',
    'form',
  ],
  [429, 'DAILY_LIMIT', '오늘 올릴 수 있는 수를 다 채웠어요. 내일 다시 올려 주세요.', 'toast'],
  [
    429,
    'SIGNUP_LIMIT',
    '이 인터넷 연결에서 오늘 가입할 수 있는 수를 다 채웠어요. 내일 다시 가입해 주세요.',
    'form',
  ],
  [
    429,
    'TOO_MANY_UPLOADS',
    '이미 올리고 있는 사진이 있어요. 다 올라간 뒤 다시 올려 주세요.',
    'toast',
  ],
  [429, 'TOO_MANY_REQUESTS', '요청이 너무 잦아요. 잠시 후 다시 시도해 주세요.', 'toast'],
  [500, 'INTERNAL_ERROR', GENERIC, 'toast'],
  [
    503,
    'SERVICE_UNAVAILABLE',
    '서비스를 잠시 사용할 수 없어요. 잠시 후 다시 시도해 주세요.',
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

  it('[MEM-13] Given 로그인이 401 OTP_INVALID, When 조회하면, Then 인증번호 필드 표시이고 3절 문구를 그 필드에 준다', () => {
    const message = '인증번호가 맞지 않아요. 인증 앱의 현재 번호를 입력해 주세요.';

    expect(errorView(apiError(401, 'OTP_INVALID'), 'form')).toEqual({
      message,
      display: 'field',
      fieldErrors: [{ field: 'otp', message }],
    });
  });

  it('[MEM-13] Given 조회 중 403 OTP_SETUP_REQUIRED, When 화면 동작을 조회하면, Then 영역 표시다', () => {
    expect(errorView(apiError(403, 'OTP_SETUP_REQUIRED'), 'query')).toMatchObject({
      message: '인증 앱을 등록한 뒤 이용할 수 있어요.',
      display: 'area',
    });
  });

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
