import { act, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { meQueryKey } from '../../api/queryClient';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  currentLocation,
  flushQueryNotifications,
  json,
  memberOf,
  renderAt,
  requestsOf,
  type ApiHandler,
  type Session,
} from '../../testing/session';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';

function failure(status: number, code: ErrorCode) {
  return Promise.resolve(json(status, { code, message: '', fieldErrors: [] }));
}

function loginAnswering(answer: () => Promise<Response>): ApiHandler {
  return ({ method, url }) =>
    method === 'POST' && url === '/api/auth/login' ? answer() : undefined;
}

function loginAs(memberType: 'USER' | 'ADMIN', { csrfAfterLogin = 200 } = {}) {
  const member = {
    ...memberOf(memberType),
    email: 'farmer@example.com',
  } satisfies components['schemas']['MemberMe'];
  let loggedIn = false;
  const handle: ApiHandler = ({ method, url }) => {
    if (method === 'POST' && url === '/api/auth/login') {
      loggedIn = true;
      return Promise.resolve(json(200, member));
    }
    if (loggedIn && url === '/api/members/me') {
      return Promise.resolve(json(200, member));
    }
    if (loggedIn && url === '/api/auth/csrf' && csrfAfterLogin !== 200) {
      return failure(csrfAfterLogin, 'INTERNAL_ERROR');
    }
    return undefined;
  };
  return { member, handle };
}

function hasOtp(body: unknown): boolean {
  return typeof body === 'object' && body !== null && 'otp' in body;
}

function csrfRequestsAfter(requests: string[], request: string): number {
  return requests.slice(requests.indexOf(request) + 1).filter((r) => r === 'GET /api/auth/csrf')
    .length;
}

function enter(path: string, handle?: ApiHandler, session: Session = 'guest') {
  return renderAt({ path, session, routes: <AppRoutes />, handle });
}

async function submitLogin(user = userEvent.setup()) {
  await user.type(await screen.findByLabelText('이메일'), 'farmer@example.com');
  await user.type(screen.getByLabelText('비밀번호'), 'farm1234');
  await user.click(screen.getByRole('button', { name: '로그인' }));
}

describe('로그인 화면', () => {
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[MEM-02] Given 로그인 화면, When 올바른 email·password 제출, Then POST /api/auth/login 뒤 GET /api/auth/csrf를 다시 부르고 me 캐시가 응답 값으로 채워진다', async () => {
    const { member, handle } = loginAs('USER');
    const { client, fetchMock } = enter('/login', handle);

    await submitLogin();

    await waitFor(() => expect(client.getQueryData(meQueryKey)).toEqual(member));
    const requests = requestsOf(fetchMock);
    const login = requests.indexOf('POST /api/auth/login');
    expect(login).toBeGreaterThan(-1);
    expect(requests.lastIndexOf('GET /api/auth/csrf')).toBeGreaterThan(login);
    expect(fetchMock.mock.calls[login]?.[1]?.body).toBe(
      JSON.stringify({ email: 'farmer@example.com', password: 'farm1234' }),
    );
  });

  it('(ID 없음) Given 로그인 화면, When 로그인 성공 뒤 화면이 자리 잡음, Then GET /api/auth/csrf는 로그인 뒤 정확히 1번이다 (6절 CSRF 토큰 처리 3번)', async () => {
    const { member, handle } = loginAs('USER');
    const { client, fetchMock } = enter('/login', handle);

    await submitLogin();
    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    await flushQueryNotifications();

    expect(client.getQueryData(meQueryKey)).toEqual(member);
    expect(csrfRequestsAfter(requestsOf(fetchMock), 'POST /api/auth/login')).toBe(1);
  });

  it('(ID 없음) Given 로그인 뒤 GET /api/auth/csrf가 500, When 올바른 email·password 제출, Then me가 응답 값으로 채워지고 이동하며 오류 박스·토스트가 없다 (6절 CSRF 토큰 처리 3번)', async () => {
    const { member, handle } = loginAs('USER', { csrfAfterLogin: 500 });
    const { client } = enter('/login?next=%2Fmy%2Fjobs', handle);

    await submitLogin();

    await waitFor(() => expect(client.getQueryData(meQueryKey)).toEqual(member));
    await waitFor(() => expect(currentLocation()).toBe('/my/jobs'));
    await flushQueryNotifications();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.queryByRole('region', { name: '알림' })).not.toBeInTheDocument();
  });

  it('[MEM-02] Given ?next=/my/jobs, When USER 로그인 성공, Then /my/jobs로 이동한다', async () => {
    enter('/login?next=%2Fmy%2Fjobs', loginAs('USER').handle);

    await submitLogin();

    await waitFor(() => expect(currentLocation()).toBe('/my/jobs'));
  });

  it('[MEM-02] Given ?next=//evil.com, When USER 로그인 성공, Then /jobs로 이동한다 (6절 next 규칙)', async () => {
    enter('/login?next=%2F%2Fevil.com', loginAs('USER').handle);

    await submitLogin();

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
  });

  it('[MEM-02] Given next 없음, When ADMIN 로그인 성공, Then /admin으로 이동한다', async () => {
    enter('/login', loginAs('ADMIN').handle);

    await submitLogin();

    await waitFor(() => expect(currentLocation()).toBe('/admin'));
  });

  it('[MEM-02] Given 로그인 API가 401, When 제출, Then 이동하지 않고 폼 상단 오류 박스에 "이메일 또는 비밀번호가 올바르지 않아요."가 보인다', async () => {
    enter(
      '/login',
      loginAnswering(() => failure(401, 'UNAUTHORIZED')),
    );

    await submitLogin();

    expect(await screen.findByRole('alert')).toHaveTextContent(
      '이메일 또는 비밀번호가 올바르지 않아요.',
    );
    expect(currentLocation()).toBe('/login');
  });

  it('[MEM-02] Given 로그인 API가 403 ACCOUNT_SUSPENDED, When 제출, Then 폼 상단 오류 박스에 3절 ACCOUNT_SUSPENDED 문구가 보인다', async () => {
    enter(
      '/login',
      loginAnswering(() => failure(403, 'ACCOUNT_SUSPENDED')),
    );

    await submitLogin();

    expect(await screen.findByRole('alert')).toHaveTextContent(
      '정지된 계정이에요. 관리자에게 문의해 주세요.',
    );
  });

  it('[MEM-11] Given 임시 비밀번호로 로그인하는 USER, When 제출, Then /jobs가 아니라 /password-change로 이동해 비밀번호 변경 폼이 보인다', async () => {
    const member = {
      ...memberOf('USER'),
      email: 'farmer@example.com',
      passwordChangeRequired: true,
    } satisfies components['schemas']['MemberMe'];
    let loggedIn = false;
    enter('/login', ({ method, url }) => {
      if (method === 'POST' && url === '/api/auth/login') {
        loggedIn = true;
        return Promise.resolve(json(200, member));
      }
      if (loggedIn && url === '/api/members/me') {
        return Promise.resolve(json(200, member));
      }
      return undefined;
    });

    await submitLogin();

    expect(await screen.findByRole('form', { name: '비밀번호 변경' })).toBeVisible();
    expect(currentLocation()).toBe('/password-change');
  });

  it('[MEM-11] Given 로그인 API가 403 TEMPORARY_PASSWORD_EXPIRED, When 제출, Then 폼 상단 오류 박스에 임시 비밀번호 만료 문구가 보이고 로그인 화면에 남는다', async () => {
    enter(
      '/login',
      loginAnswering(() => failure(403, 'TEMPORARY_PASSWORD_EXPIRED')),
    );

    await submitLogin();

    expect(await screen.findByRole('alert')).toHaveTextContent(
      '임시 비밀번호가 만료됐어요. 비밀번호 재설정을 다시 요청해 주세요.',
    );
    expect(currentLocation()).toBe('/login');
  });

  it('[MEM-09] Given 로그인 API가 423 LOGIN_LOCKED, When 제출, Then LOGIN_LOCKED 문구가 폼 상단 오류 박스에 보이고 로그인 화면에 남으며 제출 버튼이 10초 동안 비활성이다', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    enter(
      '/login',
      loginAnswering(() => failure(423, 'LOGIN_LOCKED')),
    );

    await submitLogin(userEvent.setup({ advanceTimers: vi.advanceTimersByTime }));

    expect(await screen.findByRole('alert')).toHaveTextContent(
      '로그인 실패가 많아 잠겼어요. 10분 뒤 다시 시도해 주세요.',
    );
    expect(currentLocation()).toBe('/login');
    const submit = screen.getByRole('button', { name: '로그인' });
    expect(submit).toHaveAttribute('aria-disabled', 'true');
    act(() => {
      vi.advanceTimersByTime(9_000);
    });
    expect(submit).toHaveAttribute('aria-disabled', 'true');
    act(() => {
      vi.advanceTimersByTime(1_000);
    });
    expect(submit).not.toHaveAttribute('aria-disabled', 'true');
  });

  it('[MEM-02] Given 제출 중, When 응답 대기, Then [로그인] 버튼이 비활성이다 (4.2)', async () => {
    enter(
      '/login',
      loginAnswering(() => new Promise<Response>(() => {})),
    );
    const submit = await screen.findByRole('button', { name: '로그인' });

    await submitLogin();

    expect(submit).toHaveAttribute('aria-disabled', 'true');
    expect(submit).toHaveAttribute('aria-busy', 'true');
  });

  it('[MEM-02] Given ?signup=1, When 로그인 화면 렌더, Then 폼 위에 "가입했어요. 로그인해 주세요."가 보인다', async () => {
    enter('/login?signup=1');

    const notice = await screen.findByText('가입했어요. 로그인해 주세요.');
    const form = screen.getByRole('form', { name: '로그인' });

    expect(notice).toBeVisible();
    expect(notice.compareDocumentPosition(form) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('[MEM-02] Given ?expired=1, When 로그인 화면 렌더, Then 폼 위에 세션 만료 안내가 보인다 (3절 UNAUTHORIZED)', async () => {
    enter('/login?next=%2Fmy&expired=1');

    const notice = await screen.findByText('로그인이 필요하거나 시간이 지나 로그아웃됐어요.');
    const form = screen.getByRole('form', { name: '로그인' });

    expect(notice.compareDocumentPosition(form) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('[MEM-02] Given ?expired=1 없음, When 로그인 화면 렌더, Then 세션 만료 안내가 보이지 않는다', async () => {
    enter('/login?next=%2Fmy');

    await screen.findByRole('form', { name: '로그인' });

    expect(
      screen.queryByText('로그인이 필요하거나 시간이 지나 로그아웃됐어요.'),
    ).not.toBeInTheDocument();
  });

  it('[MEM-02] Given ?signup=1 없음, When 로그인 화면 렌더, Then 가입 안내가 보이지 않는다', async () => {
    enter('/login');

    await screen.findByRole('form', { name: '로그인' });

    expect(screen.queryByText('가입했어요. 로그인해 주세요.')).not.toBeInTheDocument();
  });

  it('[MEM-12] Given 로그인 화면, When 렌더, Then "비밀번호를 잊었나요?" 링크가 /password-reset을 가리키고 옛 안내 문구는 없다', async () => {
    enter('/login');

    const form = await screen.findByRole('form', { name: '로그인' });
    const link = screen.getByRole('link', { name: '비밀번호를 잊었나요?' });

    expect(link).toHaveAttribute('href', '/password-reset');
    expect(link.compareDocumentPosition(form) & Node.DOCUMENT_POSITION_PRECEDING).toBeTruthy();
    expect(
      screen.queryByText('비밀번호를 잊었다면 관리자에게 임시 비밀번호 발급을 요청해 주세요.'),
    ).not.toBeInTheDocument();
  });

  it('[MEM-02] Given 로그인 상태 USER, When /login 진입, Then /jobs로 이동한다 (GuestOnly)', async () => {
    enter('/login', undefined, 'USER');

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    expect(screen.queryByRole('form', { name: '로그인' })).not.toBeInTheDocument();
  });

  it('[MEM-13] Given 인증 앱을 등록한 ADMIN, When 비밀번호 제출 뒤 OTP_REQUIRED를 받고 인증번호를 넣어 다시 제출, Then 인증번호 입력에 초점이 가고 세 값을 함께 보내 /admin으로 이동한다', async () => {
    const user = userEvent.setup();
    const member = memberOf('ADMIN');
    let loggedIn = false;
    const { fetchMock } = enter('/login', ({ method, url, body }) => {
      if (method === 'POST' && url === '/api/auth/login') {
        if (hasOtp(body)) {
          loggedIn = true;
          return Promise.resolve(json(200, member));
        }
        return failure(401, 'OTP_REQUIRED');
      }
      return loggedIn && url === '/api/members/me' ? Promise.resolve(json(200, member)) : undefined;
    });

    await submitLogin(user);

    const otp = await screen.findByLabelText('인증번호');
    expect(otp).toHaveFocus();
    expect(screen.getByText('인증 앱에 표시된 6자리 번호를 입력해 주세요.')).toBeVisible();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    await user.type(otp, '123456');
    await user.click(screen.getByRole('button', { name: '로그인' }));

    await waitFor(() => expect(currentLocation()).toBe('/admin'));
    const logins = fetchMock.mock.calls.filter(([url]) => url === '/api/auth/login');
    expect(logins.at(-1)?.[1]?.body).toBe(
      JSON.stringify({ email: 'farmer@example.com', password: 'farm1234', otp: '123456' }),
    );
  });

  it('[MEM-13] Given 인증번호 입력이 보이는 로그인 화면, When 숫자 6자리가 아닌 값으로 제출, Then 요청하지 않고 "인증번호는 숫자 6자리입니다."를 보인다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      '/login',
      loginAnswering(() => failure(401, 'OTP_REQUIRED')),
    );
    await submitLogin(user);
    await user.type(await screen.findByLabelText('인증번호'), '12a');
    const before = requestsOf(fetchMock).filter((r) => r === 'POST /api/auth/login').length;

    await user.click(screen.getByRole('button', { name: '로그인' }));

    expect(await screen.findByText('인증번호는 숫자 6자리입니다.')).toBeVisible();
    expect(requestsOf(fetchMock).filter((r) => r === 'POST /api/auth/login')).toHaveLength(before);
  });

  it('[MEM-13] Given 인증번호 입력이 보이는 로그인 화면, When 서버가 OTP_INVALID, Then 인증번호 입력을 비우고 그 아래에 3절 문구를 보이며 로그인 화면에 남는다', async () => {
    const user = userEvent.setup();
    enter('/login', ({ method, url, body }) =>
      method === 'POST' && url === '/api/auth/login'
        ? failure(401, hasOtp(body) ? 'OTP_INVALID' : 'OTP_REQUIRED')
        : undefined,
    );
    await submitLogin(user);
    const otp = await screen.findByLabelText('인증번호');
    await user.type(otp, '654321');

    await user.click(screen.getByRole('button', { name: '로그인' }));

    expect(
      await screen.findByText('인증번호가 맞지 않아요. 인증 앱의 현재 번호를 입력해 주세요.'),
    ).toBeVisible();
    expect(otp).toHaveValue('');
    expect(screen.queryByText('이메일 또는 비밀번호가 올바르지 않아요.')).not.toBeInTheDocument();
    expect(currentLocation()).toBe('/login');
  });

  it('[MEM-13] Given 인증번호 입력이 보이는 로그인 화면, When 이메일을 다른 계정으로 바꿔 인증번호 없이 제출, Then 인증번호 입력이 사라지고 이메일과 비밀번호만 보낸다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/login', ({ method, url, body }) => {
      if (method === 'POST' && url === '/api/auth/login') {
        return hasOtp(body) ? failure(401, 'OTP_INVALID') : failure(401, 'OTP_REQUIRED');
      }
      return undefined;
    });
    await submitLogin(user);
    await user.type(await screen.findByLabelText('인증번호'), '12');

    const email = screen.getByLabelText('이메일');
    await user.clear(email);
    await user.type(email, 'other@example.com');

    expect(screen.queryByLabelText('인증번호')).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '로그인' }));
    await waitFor(() => expect(screen.getByLabelText('인증번호')).toHaveValue(''));
    const logins = fetchMock.mock.calls.filter(([url]) => url === '/api/auth/login');
    expect(logins.at(-1)?.[1]?.body).toBe(
      JSON.stringify({ email: 'other@example.com', password: 'farm1234' }),
    );
    expect(screen.queryByText('인증번호는 숫자 6자리입니다.')).not.toBeInTheDocument();
  });
});
