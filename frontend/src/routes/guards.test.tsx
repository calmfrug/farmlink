import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { meQueryKey } from '../api/queryClient';
import {
  currentLocation,
  flushQueryNotifications,
  json,
  renderAt,
  type Session,
} from '../testing/session';
import { GuestOnly, RequireAdmin, RequireAuth, RequireUser } from './guards';

const routes = (
  <Routes>
    <Route element={<GuestOnly />}>
      <Route path="/login" element={<p>로그인 화면</p>} />
    </Route>
    <Route element={<RequireUser />}>
      <Route path="/my/jobs" element={<p>내 공고 화면</p>} />
      <Route path="/jobs/new" element={<input aria-label="제목" />} />
    </Route>
    <Route element={<RequireAuth />}>
      <Route path="/my" element={<p>마이페이지 화면</p>} />
    </Route>
    <Route element={<RequireAdmin />}>
      <Route path="/admin/members" element={<p>회원 목록 화면</p>} />
    </Route>
    <Route path="*" element={<p>다른 화면</p>} />
  </Routes>
);

function enter(path: string, session: Session) {
  renderAt({ path, session, routes });
}

describe('라우트 가드', () => {
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given me를 받기 전, When 보호 경로 렌더하고 1초가 지남, Then 스켈레톤이 보인다', () => {
    vi.useFakeTimers();
    enter('/my/jobs', 'pending');
    act(() => {
      vi.advanceTimersByTime(1000);
    });

    expect(screen.getByRole('status', { name: '불러오는 중' })).toBeVisible();
    expect(screen.queryByText('내 공고 화면')).not.toBeInTheDocument();
  });

  it.each([
    ['RequireUser', '/my/jobs', '/login?next=%2Fmy%2Fjobs'],
    ['RequireAuth', '/my', '/login?next=%2Fmy'],
    ['RequireAdmin', '/admin/members?page=2', '/login?next=%2Fadmin%2Fmembers%3Fpage%3D2'],
  ])(
    '(ID 없음) Given 비로그인, When %s 경로 진입, Then /login?next=현재경로로 이동한다',
    async (_guard, path, expected) => {
      enter(path, 'guest');

      await waitFor(() => expect(currentLocation()).toBe(expected));
      expect(screen.getByText('로그인 화면')).toBeVisible();
    },
  );

  it('(ID 없음) Given ADMIN, When RequireUser 경로 진입, Then 권한 없음 화면과 /admin 링크다', async () => {
    enter('/my/jobs', 'ADMIN');

    const forbidden = await screen.findByRole('heading', { name: '접근 권한이 없어요.' });

    expect(forbidden).toBeVisible();
    expect(screen.getByRole('link')).toHaveAttribute('href', '/admin');
    expect(screen.queryByText('내 공고 화면')).not.toBeInTheDocument();
  });

  it('(ID 없음) Given USER, When RequireAdmin 경로 진입, Then 권한 없음 화면과 /jobs 링크다', async () => {
    enter('/admin/members', 'USER');

    const forbidden = await screen.findByRole('heading', { name: '접근 권한이 없어요.' });

    expect(forbidden).toBeVisible();
    expect(screen.getByRole('link')).toHaveAttribute('href', '/jobs');
    expect(screen.queryByRole('main')).not.toBeInTheDocument();
    expect(screen.queryByText('회원 목록 화면')).not.toBeInTheDocument();
  });

  it('(ID 없음) Given 로그인한 USER, When /login?next=/\\t/example.com 진입, Then 기본 경로 /jobs로 이동한다', async () => {
    enter('/login?next=%2F%09%2Fexample.com', 'USER');

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
  });

  it.each<Session>(['USER', 'ADMIN'])(
    '(ID 없음) Given %s, When RequireAuth 경로(/my) 진입, Then 통과한다',
    async (session) => {
      enter('/my', session);

      expect(await screen.findByText('마이페이지 화면')).toBeVisible();
    },
  );

  it.each<[Session, string]>([
    ['USER', '/jobs'],
    ['ADMIN', '/admin'],
  ])(
    '(ID 없음) Given 로그인 상태 %s, When GuestOnly 경로 진입, Then %s로 이동한다',
    async (session, expected) => {
      enter('/login', session);

      await waitFor(() => expect(currentLocation()).toBe(expected));
      expect(screen.queryByText('로그인 화면')).not.toBeInTheDocument();
    },
  );

  it('(ID 없음) Given 비로그인, When GuestOnly 경로 진입, Then 화면을 보인다', async () => {
    enter('/login', 'guest');

    expect(await screen.findByText('로그인 화면')).toBeVisible();
    expect(
      within(document.body)
        .queryAllByRole('status')
        .filter((status) => !status.hasAttribute('data-astryx-live-region')),
    ).toHaveLength(0);
  });

  it('(ID 없음) Given USER가 RequireUser 화면에서 입력 중, When me 재조회가 500, Then 직전 me로 화면과 입력값이 그대로다', async () => {
    const { client, fetchMock } = renderAt({ path: '/jobs/new', session: 'USER', routes });
    await userEvent.type(await screen.findByLabelText('제목'), '사과 수확');
    fetchMock.mockImplementation(() =>
      Promise.resolve(json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] })),
    );

    await act(() => client.invalidateQueries({ queryKey: meQueryKey }));
    await flushQueryNotifications();

    expect(screen.getByLabelText('제목')).toHaveValue('사과 수확');
    expect(screen.queryByRole('button', { name: '다시 시도' })).not.toBeInTheDocument();
  });
});
