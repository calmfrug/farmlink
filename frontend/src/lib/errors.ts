import { ApiError, type ErrorCode, type FieldError } from '../api/client';
import { fill } from './limits';

export type ErrorTrigger = 'query' | 'action' | 'form';

export type ErrorDisplay =
  'field' | 'form' | 'toast' | 'area' | 'forbidden' | 'notFound' | 'redirect';

export type ErrorView = {
  message: string;
  display: ErrorDisplay;
  fieldErrors: readonly FieldError[];
};

const GENERIC_MESSAGE = '잠시 문제가 생겼어요. 다시 시도해 주세요.';
export const SESSION_EXPIRED_MESSAGE = '로그인이 필요하거나 시간이 지나 로그아웃됐어요.';

export function errorView(error: unknown, trigger: ErrorTrigger): ErrorView {
  if (!(error instanceof ApiError) || error.code === null) {
    return generic(trigger);
  }
  return byCode(error.code, error.fieldErrors, trigger);
}

export function showsInForm(error: unknown): boolean {
  const { display } = errorView(error, 'form');
  return display === 'field' || display === 'form';
}

export const OTP_HINT = '인증 앱에 표시된 6자리 번호를 입력해 주세요.';
const OTP_INVALID_MESSAGE = '인증번호가 맞지 않아요. 인증 앱의 현재 번호를 입력해 주세요.';
const OTP_INVALID_FIELD: FieldError = { field: 'otp', message: OTP_INVALID_MESSAGE };

function byCode(
  code: ErrorCode,
  fieldErrors: readonly FieldError[],
  trigger: ErrorTrigger,
): ErrorView {
  const view = (message: string, display: ErrorDisplay): ErrorView => ({
    message,
    display,
    fieldErrors: [],
  });
  switch (code) {
    case 'INVALID_INPUT':
      return invalidInput(fieldErrors, trigger);
    case 'UNAUTHORIZED':
      return view(SESSION_EXPIRED_MESSAGE, 'redirect');
    case 'OTP_REQUIRED':
      return view(OTP_HINT, 'form');
    case 'OTP_INVALID':
      return { message: OTP_INVALID_MESSAGE, display: 'field', fieldErrors: [OTP_INVALID_FIELD] };
    case 'FORBIDDEN':
      return view('접근 권한이 없어요', trigger === 'query' ? 'forbidden' : 'toast');
    case 'ACCOUNT_SUSPENDED':
      return view('정지된 계정이에요. 관리자에게 문의해 주세요.', 'form');
    case 'TEMPORARY_PASSWORD_EXPIRED':
      return view('임시 비밀번호가 만료됐어요. 비밀번호 재설정을 다시 요청해 주세요.', 'form');
    case 'PASSWORD_CHANGE_REQUIRED':
      return view('비밀번호를 바꾼 뒤 이용할 수 있어요.', trigger === 'query' ? 'area' : 'toast');
    case 'OTP_SETUP_REQUIRED':
      return view('인증 앱을 등록한 뒤 이용할 수 있어요.', trigger === 'query' ? 'area' : 'toast');
    case 'NOT_FOUND':
      return view('요청한 내용을 찾을 수 없어요', trigger === 'query' ? 'notFound' : 'toast');
    case 'INVALID_STATE':
      return view('현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.', 'toast');
    case 'HEADCOUNT_FULL':
      return view('모집 인원이 마감됐어요', 'toast');
    case 'SCHEDULE_CONFLICT':
      return view('이미 수락된 다른 근무와 날짜가 겹쳐요', 'toast');
    case 'DUPLICATE':
      return {
        message: '이미 처리된 요청이에요. 화면을 새로 불러왔어요.',
        display: fieldErrors.length > 0 ? 'field' : 'toast',
        fieldErrors,
      };
    case 'BLOCKED':
      return view('차단 관계인 회원의 공고에는 지원할 수 없어요.', 'toast');
    case 'WITHDRAW_BLOCKED':
      return view(
        '진행 중인 공고, 근무, 지급하지 않은 정산이 있어 탈퇴할 수 없어요. 아래 화면에서 먼저 정리해 주세요.',
        'form',
      );
    case 'REVIEW_WINDOW_CLOSED':
      return view('평가 가능 기간이 지났어요.', 'form');
    case 'ACCEPT_CANCEL_LIMIT':
      return view(
        '이 공고에서 수락을 여러 번 취소해 지금은 더 취소할 수 없어요. 출근하지 않은 작업자는 노쇼로 처리해 주세요.',
        'toast',
      );
    case 'ATTENDANCE_UNCHECKED':
      return view(
        '출근을 처리하지 않은 근무가 있어 취소할 수 없어요. 출근으로 처리한 뒤 취소해 주세요. 노쇼로 처리하면 이의 기한까지 취소할 수 없어요.',
        'toast',
      );
    case 'ATTENDANCE_AWAITING_POSTER':
      return view(
        '구인자가 지난 근무의 출근을 아직 처리하지 않아 취소할 수 없어요. 처리된 뒤에 취소해 주세요.',
        'toast',
      );
    case 'PHOTO_QUOTA':
      return view(
        '사진 용량을 다 썼어요. 모집 중인 공고의 사진을 지운 뒤 다시 올려 주세요.',
        'toast',
      );
    case 'TOO_MANY_ROWS':
      return view('엑셀로 받을 수 있는 행 수를 넘었어요. 조건을 좁혀 주세요.', 'toast');
    case 'CONFLICT_RETRY':
      return view('다른 요청과 겹쳐 처리하지 못했어요. 잠시 후 다시 시도해 주세요.', 'toast');
    case 'PAYLOAD_TOO_LARGE':
      return view(fill('파일이 너무 커요. {FILE_MAX_MB}MB 이하로 올려 주세요.'), 'field');
    case 'FILE_INVALID':
      return view(
        fill(
          '올리지 못한 사진이에요. jpg, jpeg, png 형식인지, 파일 이름이 {FILE_NAME_MAX}자 이하인지, 공고당 {FILE_MAX_COUNT}장을 넘지 않았는지 확인해 주세요.',
        ),
        'field',
      );
    case 'LOGIN_LOCKED':
      return view(
        fill('로그인 실패가 많아 잠겼어요. {LOGIN_LOCK_MINUTES}분 뒤 다시 시도해 주세요.'),
        'form',
      );
    case 'PASSWORD_LOCKED':
      return view(
        fill(
          '현재 비밀번호를 여러 번 틀려 잠겼어요. {LOGIN_LOCK_MINUTES}분 뒤 다시 시도해 주세요.',
        ),
        'form',
      );
    case 'DAILY_LIMIT':
      return view('오늘 올릴 수 있는 수를 다 채웠어요. 내일 다시 올려 주세요.', 'toast');
    case 'SIGNUP_LIMIT':
      return view(
        '이 인터넷 연결에서 오늘 가입할 수 있는 수를 다 채웠어요. 내일 다시 가입해 주세요.',
        'form',
      );
    case 'TOO_MANY_UPLOADS':
      return view('이미 올리고 있는 사진이 있어요. 다 올라간 뒤 다시 올려 주세요.', 'toast');
    case 'TOO_MANY_REQUESTS':
      return view('요청이 너무 잦아요. 잠시 후 다시 시도해 주세요.', 'toast');
    case 'SERVICE_UNAVAILABLE':
      return {
        ...generic(trigger),
        message: '서비스를 잠시 사용할 수 없어요. 잠시 후 다시 시도해 주세요.',
      };
    case 'CSRF_INVALID':
    case 'METHOD_NOT_ALLOWED':
    case 'UNSUPPORTED_MEDIA_TYPE':
    case 'INTERNAL_ERROR':
      return generic(trigger);
    default: {
      const exhaustive: never = code;
      return exhaustive;
    }
  }
}

function invalidInput(fieldErrors: readonly FieldError[], trigger: ErrorTrigger): ErrorView {
  const message = '입력값을 확인해 주세요.';
  switch (trigger) {
    case 'form':
      return { message, display: fieldErrors.length > 0 ? 'field' : 'form', fieldErrors };
    case 'action':
      return { message, display: 'toast', fieldErrors: [] };
    case 'query':
      return { message, display: 'area', fieldErrors: [] };
    default: {
      const exhaustive: never = trigger;
      return exhaustive;
    }
  }
}

function generic(trigger: ErrorTrigger): ErrorView {
  return {
    message: GENERIC_MESSAGE,
    display: trigger === 'query' ? 'area' : 'toast',
    fieldErrors: [],
  };
}

export function isTooManyRows(error: unknown): boolean {
  return error instanceof ApiError && error.code === 'TOO_MANY_ROWS';
}
