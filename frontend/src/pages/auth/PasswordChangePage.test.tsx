import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { PasswordChangeGate, RequireAdmin, RequireAuth, RequireUser } from '../../routes/guards';
import { currentLocation, json, memberOf, renderAt } from '../../testing/session';
import { PasswordChangePage } from './PasswordChangePage';

const routes = (
  <PasswordChangeGate>
    <Routes>
      <Route path="/jobs" element={<p>공고 목록 화면</p>} />
      <Route element={<RequireUser />}>
        <Route path="/my/jobs" element={<p>내 공고 화면</p>} />
      </Route>
      <Route element={<RequireAuth />}>
        <Route path="/password-change" element={<PasswordChangePage />} />
      </Route>
      <Route element={<RequireAdmin />}>
        <Route path="/admin/members" element={<p>회원 목록 화면</p>} />
      </Route>
      <Route path="*" element={<p>다른 화면</p>} />
    </Routes>
  </PasswordChangeGate>
);

function enter(path: string, memberType: 'USER' | 'ADMIN', required: { value: boolean }) {
  return renderAt({
    path,
    session: memberType,
    routes,
    handle: ({ method, url }) => {
      if (url === '/api/members/me') {
        return Promise.resolve(
          json(200, { ...memberOf(memberType), passwordChangeRequired: required.value }),
        );
      }
      if (method === 'PATCH' && url === '/api/members/me/password') {
        required.value = false;
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      return undefined;
    },
  });
}

describe('비밀번호 변경 강제', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[MEM-11] Given passwordChangeRequired인 회원, When 회원 경로 진입, Then /password-change로 이동하고 안내 문구와 비밀번호 변경 폼이 보인다', async () => {
    enter('/my/jobs', 'USER', { value: true });

    await waitFor(() => expect(currentLocation()).toBe('/password-change'));
    expect(
      screen.getByText(
        '임시 비밀번호나 처음 받은 비밀번호로 로그인했어요. 새 비밀번호로 바꿔야 다른 화면을 쓸 수 있어요.',
      ),
    ).toBeVisible();
    expect(screen.getByRole('form', { name: '비밀번호 변경' })).toBeVisible();
    expect(screen.queryByText('내 공고 화면')).not.toBeInTheDocument();
  });

  it('[MEM-11] Given passwordChangeRequired인 회원, When 가드 없는 공개 경로 진입, Then /password-change로 이동한다', async () => {
    enter('/jobs', 'USER', { value: true });

    await waitFor(() => expect(currentLocation()).toBe('/password-change'));
    expect(screen.queryByText('공고 목록 화면')).not.toBeInTheDocument();
  });

  it('[MEM-11] Given passwordChangeRequired인 관리자, When 관리자 경로 진입, Then /password-change로 이동한다', async () => {
    enter('/admin/members', 'ADMIN', { value: true });

    await waitFor(() => expect(currentLocation()).toBe('/password-change'));
    expect(screen.queryByText('회원 목록 화면')).not.toBeInTheDocument();
  });

  it('[MEM-11] Given 강제 변경 화면, When 비밀번호를 바꿈, Then me를 다시 받아 /jobs로 이동한다', async () => {
    const user = userEvent.setup();
    enter('/password-change', 'USER', { value: true });
    const form = await screen.findByRole('form', { name: '비밀번호 변경' });

    await user.type(within(form).getByLabelText('현재 비밀번호'), 'temp1234abcd');
    await user.type(within(form).getByLabelText('새 비밀번호'), 'newfarm1234');
    await user.type(within(form).getByLabelText('새 비밀번호 확인'), 'newfarm1234');
    await user.click(within(form).getByRole('button', { name: '변경' }));

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
  });

  it('[MEM-11] Given 변경이 필요 없는 관리자, When /password-change 진입, Then /admin으로 이동한다', async () => {
    enter('/password-change', 'ADMIN', { value: false });

    await waitFor(() => expect(currentLocation()).toBe('/admin'));
  });
});
