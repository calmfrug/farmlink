import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  currentLocation,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
  type Session,
} from '../../testing/session';

const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';
const EMAIL_MESSAGE = '이메일 형식이 맞지 않습니다. name@example.com처럼 100자 이하로 입력하세요.';
const DONE = '요청을 받았어요. 관리자가 확인하면 가입한 연락처로 임시 비밀번호를 알려요.';
const INTRO =
  '가입한 이메일을 입력하면 관리자에게 비밀번호 재설정을 요청해요. 관리자가 가입한 연락처로 본인을 확인한 뒤 임시 비밀번호를 알려요.';

type Sent = { method: string; url: string; body: unknown };

function resetApi(answer: () => Promise<Response>, sent: Sent[] = []): ApiHandler {
  return (request) => {
    if (request.method === 'POST' && request.url === '/api/auth/password-reset-request') {
      sent.push(request);
      return answer();
    }
    return undefined;
  };
}

const accepted = () => Promise.resolve(new Response(null, { status: 204 }));

function enter(handle?: ApiHandler, session: Session = 'guest') {
  return renderAt({ path: '/password-reset', session, routes: <AppRoutes />, handle });
}

function resetRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((request) => request.includes('password-reset-request'));
}

async function submit(email: string) {
  const user = userEvent.setup();
  const input = await screen.findByLabelText('이메일');
  if (email !== '') {
    await user.type(input, email);
  }
  await user.click(screen.getByRole('button', { name: '재설정 요청' }));
  return user;
}

describe('비밀번호 재설정 요청 화면', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-12] Given /password-reset, When 렌더, Then 이메일 입력, [재설정 요청], 안내 문구, "로그인으로 돌아가기" 링크가 보인다', async () => {
    enter();

    expect(await screen.findByLabelText('이메일')).toBeVisible();
    expect(screen.getByRole('button', { name: '재설정 요청' })).toBeVisible();
    expect(screen.getByText(INTRO)).toBeVisible();
    expect(screen.getByRole('link', { name: '로그인으로 돌아가기' })).toHaveAttribute(
      'href',
      '/login',
    );
  });

  it('[MEM-12] Given 이메일을 비움, When [재설정 요청], Then 요청하지 않고 5절 "모든 필수 입력" 문구가 보인다', async () => {
    const { fetchMock } = enter(resetApi(accepted));

    await submit('');

    expect(await screen.findByLabelText('이메일')).toHaveAccessibleDescription(REQUIRED);
    expect(resetRequests(fetchMock)).toHaveLength(0);
  });

  it('[MEM-12] Given 이메일 형식이 아닌 값, When [재설정 요청], Then 요청하지 않고 5절 email 문구가 보인다', async () => {
    const { fetchMock } = enter(resetApi(accepted));

    await submit('not-an-email');

    expect(await screen.findByLabelText('이메일')).toHaveAccessibleDescription(EMAIL_MESSAGE);
    expect(resetRequests(fetchMock)).toHaveLength(0);
  });

  it('[MEM-12] Given 올바른 이메일, When [재설정 요청], Then POST /api/auth/password-reset-request 본문이 { email }이고 제출 중 버튼이 비활성이다', async () => {
    const sent: Sent[] = [];
    let release: (response: Response) => void = () => undefined;
    enter(
      resetApi(
        () =>
          new Promise<Response>((resolve) => {
            release = resolve;
          }),
        sent,
      ),
    );

    await submit('farmer@example.com');

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({ email: 'farmer@example.com' });
    expect(screen.getByRole('button', { name: '재설정 요청' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    release(new Response(null, { status: 204 }));
    expect(await screen.findByText(DONE)).toBeVisible();
  });

  it('[MEM-12] Given 응답 204, When 완료, Then 폼 자리에 완료 안내가 보이고 토스트와 이동이 없다', async () => {
    enter(resetApi(accepted));

    await submit('farmer@example.com');

    expect(await screen.findByText(DONE)).toBeVisible();
    expect(screen.queryByLabelText('이메일')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '재설정 요청' })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: '로그인으로 돌아가기' })).toBeVisible();
    const visible = (element: HTMLElement) => !element.hasAttribute('data-astryx-live-region');
    expect(screen.queryAllByRole('status').filter(visible)).toHaveLength(0);
    expect(screen.queryAllByRole('alert').filter(visible)).toHaveLength(0);
    expect(screen.queryByRole('region', { name: '알림' })).not.toBeInTheDocument();
    expect(currentLocation()).toBe('/password-reset');
  });

  it('[MEM-12] Given 서버가 400 INVALID_INPUT field email, When 응답, Then 이메일 입력 아래에 오류가 보이고 성공 안내는 없다', async () => {
    enter(
      resetApi(() =>
        Promise.resolve(
          json(400, {
            code: 'INVALID_INPUT',
            message: '',
            fieldErrors: [{ field: 'email', message: '서버가 거절한 이메일입니다.' }],
          }),
        ),
      ),
    );

    await submit('farmer@example.com');

    await waitFor(() =>
      expect(screen.getByLabelText('이메일')).toHaveAccessibleDescription(
        '서버가 거절한 이메일입니다.',
      ),
    );
    expect(screen.queryByText(DONE)).not.toBeInTheDocument();
  });

  it('[MEM-12] Given 로그인한 회원이 /password-reset으로 이동, When 렌더, Then GuestOnly 가드가 /jobs로 보낸다', async () => {
    enter(undefined, 'USER');

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    expect(screen.queryByRole('button', { name: '재설정 요청' })).not.toBeInTheDocument();
  });
});
