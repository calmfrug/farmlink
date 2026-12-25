import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router-dom';
import { renderSVG } from 'uqr';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AccountSetupGate, RequireAdmin, RequireAuth } from '../../routes/guards';
import { currentLocation, json, memberOf, renderAt, requestsOf } from '../../testing/session';
import { PasswordChangePage } from './PasswordChangePage';
import { OtpSetupPage } from './OtpSetupPage';

const SECRET = 'JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP';
const URI = `otpauth://totp/farmlink:admin%40example.com?secret=${SECRET}&issuer=farmlink`;

const routes = (
  <AccountSetupGate>
    <Routes>
      <Route element={<RequireAuth />}>
        <Route path="/password-change" element={<PasswordChangePage />} />
      </Route>
      <Route element={<RequireAdmin />}>
        <Route path="/otp-setup" element={<OtpSetupPage />} />
        <Route path="/admin/members" element={<p>회원 목록 화면</p>} />
      </Route>
      <Route path="*" element={<p>다른 화면</p>} />
    </Routes>
  </AccountSetupGate>
);

type State = { otpSetupRequired: boolean; passwordChangeRequired?: boolean };

function enter(path: string, state: State, confirm?: () => Promise<Response>) {
  return renderAt({
    path,
    session: 'ADMIN',
    routes,
    handle: ({ method, url }) => {
      if (url === '/api/members/me') {
        return Promise.resolve(
          json(200, {
            ...memberOf('ADMIN'),
            passwordChangeRequired: state.passwordChangeRequired ?? false,
            otpSetupRequired: state.otpSetupRequired,
          }),
        );
      }
      if (method === 'POST' && url === '/api/admin/otp') {
        return Promise.resolve(json(200, { secret: SECRET, otpauthUri: URI }));
      }
      if (method === 'POST' && url === '/api/admin/otp/confirm') {
        if (confirm !== undefined) {
          return confirm();
        }
        state.otpSetupRequired = false;
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      return undefined;
    },
  });
}

describe('인증 앱 등록', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-13] Given 인증 앱을 등록하지 않은 관리자, When 관리자 경로 진입, Then /otp-setup으로 이동해 4자리씩 끊은 설정 키와 인증 앱 링크가 보인다', async () => {
    enter('/admin/members', { otpSetupRequired: true });

    await waitFor(() => expect(currentLocation()).toBe('/otp-setup'));
    expect(await screen.findByText('JBSW Y3DP EHPK 3PXP JBSW Y3DP EHPK 3PXP')).toBeVisible();
    expect(screen.getByRole('link', { name: '인증 앱에서 열기' })).toHaveAttribute('href', URI);
    expect(
      screen.getByText(
        '관리자는 로그인할 때 인증 앱의 6자리 번호도 입력해요. 인증 앱에 아래 설정 키를 추가한 뒤 앱에 표시된 번호를 입력해 주세요.',
      ),
    ).toBeVisible();
    expect(screen.queryByText('회원 목록 화면')).not.toBeInTheDocument();
  });

  it('[MEM-13] Given 등록 화면, When 설정 키를 받음, Then 인증 앱 링크와 같은 주소를 담은 QR 코드가 보인다', async () => {
    enter('/otp-setup', { otpSetupRequired: true });

    const image = await screen.findByRole('img', { name: '인증 앱 등록 QR 코드' });
    expect(image).toHaveAttribute(
      'src',
      `data:image/svg+xml,${encodeURIComponent(renderSVG(URI, { border: 4 }))}`,
    );
    expect(screen.getByText('인증 앱으로 찍으면 설정 키를 입력하지 않아도 돼요.')).toBeVisible();
  });

  it('[MEM-13] Given 등록 화면, When 인증번호를 넣고 [등록하기], Then 그 번호를 보내고 "인증 앱을 등록했어요" 토스트 뒤 /admin으로 이동한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/otp-setup', { otpSetupRequired: true });
    await screen.findByText('JBSW Y3DP EHPK 3PXP JBSW Y3DP EHPK 3PXP');

    await user.type(screen.getByLabelText('인증번호'), '123456');
    await user.click(screen.getByRole('button', { name: '등록하기' }));

    expect(await screen.findByText('인증 앱을 등록했어요')).toBeVisible();
    await waitFor(() => expect(currentLocation()).toBe('/admin'));
    const confirm = fetchMock.mock.calls.find(([url]) => url === '/api/admin/otp/confirm');
    expect(confirm?.[1]?.body).toBe(JSON.stringify({ code: '123456' }));
  });

  it('[MEM-13] Given 등록 화면, When 숫자 6자리가 아닌 값으로 [등록하기], Then 요청하지 않고 "인증번호는 숫자 6자리입니다."를 보인다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/otp-setup', { otpSetupRequired: true });
    await screen.findByText('JBSW Y3DP EHPK 3PXP JBSW Y3DP EHPK 3PXP');

    await user.type(screen.getByLabelText('인증번호'), '12345');
    await user.click(screen.getByRole('button', { name: '등록하기' }));

    expect(await screen.findByText('인증번호는 숫자 6자리입니다.')).toBeVisible();
    expect(requestsOf(fetchMock)).not.toContain('POST /api/admin/otp/confirm');
  });

  it('[MEM-13] Given 등록 화면, When 서버가 400 INVALID_INPUT field code, Then 인증번호 입력 아래에 그 문구가 보이고 등록 화면에 남는다', async () => {
    const user = userEvent.setup();
    const message = '인증번호가 맞지 않습니다. 인증 앱의 현재 번호를 입력하세요.';
    enter('/otp-setup', { otpSetupRequired: true }, () =>
      Promise.resolve(
        json(400, {
          code: 'INVALID_INPUT',
          message: '',
          fieldErrors: [{ field: 'code', message }],
        }),
      ),
    );
    await screen.findByText('JBSW Y3DP EHPK 3PXP JBSW Y3DP EHPK 3PXP');

    await user.type(screen.getByLabelText('인증번호'), '654321');
    await user.click(screen.getByRole('button', { name: '등록하기' }));

    expect(await screen.findByText(message)).toBeVisible();
    expect(screen.getByLabelText('인증번호')).toHaveAttribute('aria-invalid', 'true');
    expect(currentLocation()).toBe('/otp-setup');
  });

  it('[MEM-13] Given 비밀번호도 바꿔야 하는 관리자, When 관리자 경로 진입, Then 비밀번호 변경 화면이 먼저다', async () => {
    enter('/admin/members', { otpSetupRequired: true, passwordChangeRequired: true });

    await waitFor(() => expect(currentLocation()).toBe('/password-change'));
    expect(screen.getByRole('form', { name: '비밀번호 변경' })).toBeVisible();
  });

  it('[MEM-13] Given 인증 앱을 등록한 관리자, When /otp-setup 진입, Then 키를 요청하지 않고 /admin으로 이동한다', async () => {
    const { fetchMock } = enter('/otp-setup', { otpSetupRequired: false });

    await waitFor(() => expect(currentLocation()).toBe('/admin'));
    expect(requestsOf(fetchMock)).not.toContain('POST /api/admin/otp');
  });
});
