import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { currentLocation, json, renderAt, type Session } from '../testing/session';
import { AppLayout } from './AppLayout';
import { AstryxProviders } from './AstryxProviders';

const routes = (
  <AstryxProviders>
    <Routes>
      <Route element={<AppLayout />}>
        <Route path="*" element={<p>본문</p>} />
      </Route>
    </Routes>
  </AstryxProviders>
);

function enter(path: string, session: Session) {
  return renderAt({
    path,
    session,
    routes,
    handle: ({ url }) =>
      url === '/api/notifications/unread-count'
        ? Promise.resolve(json(200, { count: 2 }))
        : undefined,
  });
}

function narrowScreen() {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: true,
    media: query,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }));
}

async function menu(name: string) {
  return within(await screen.findByRole('navigation', { name }));
}

function linksOf(nav: Awaited<ReturnType<typeof menu>>) {
  return nav.getAllByRole('link').map((link) => [link.textContent, link.getAttribute('href')]);
}

function currentsOf(nav: Awaited<ReturnType<typeof menu>>) {
  return nav
    .getAllByRole('link')
    .filter((link) => link.hasAttribute('aria-current'))
    .map((link) => [link.textContent, link.getAttribute('aria-current')]);
}

async function openNameMenu(name: string) {
  await userEvent.click(await (await menu('주 메뉴')).findByRole('button', { name }));
  return within(await screen.findByRole('menu'));
}

describe('상단 메뉴, 갈래 탭, 아래 메뉴', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[NOT-01] Given 안 읽은 알림 2건, When 상단 메뉴 렌더, Then 알림 링크의 이름에 안 읽은 수가 있다', async () => {
    enter('/jobs', 'USER');

    const link = await (
      await menu('주 메뉴')
    ).findByRole('link', { name: '알림 안 읽은 알림 2개' });
    expect(link).toHaveAttribute('href', '/my/notifications');
  });

  it('(ID 없음) Given 회원이 /jobs, When 렌더, Then 상단 메뉴에 일자리, 내 일정, 공고 관리가 있고 일자리가 현재 쪽이며 갈래 탭은 없다', async () => {
    enter('/jobs', 'USER');

    const nav = await menu('주 메뉴');
    await nav.findByRole('link', { name: '일자리' });
    expect(linksOf(nav).slice(0, 4)).toEqual([
      ['farmlink', '/'],
      ['일자리', '/jobs'],
      ['내 일정', '/my/applications'],
      ['공고 관리', '/my/jobs'],
    ]);
    expect(currentsOf(nav)).toEqual([['일자리', 'page']]);
    expect(nav.getByRole('button', { name: '김농부' })).not.toHaveAttribute('aria-current');
    expect(screen.queryByRole('navigation', { name: '하위 메뉴' })).not.toBeInTheDocument();
  });

  it('(ID 없음) Given 비로그인, When 렌더, Then 일자리, 로그인, 가입만 있고 일자리가 현재 쪽이다', async () => {
    enter('/jobs', 'guest');

    const nav = await menu('주 메뉴');
    await nav.findByRole('link', { name: '로그인' });
    expect(linksOf(nav)).toEqual([
      ['farmlink', '/'],
      ['일자리', '/jobs'],
      ['로그인', '/login'],
      ['가입', '/signup'],
    ]);
    expect(currentsOf(nav)).toEqual([['일자리', 'page']]);
  });

  it.each([
    [
      '/my/applications',
      '내 일정',
      [
        ['내 지원', '/my/applications'],
        ['받은 제안', '/my/offers'],
        ['정산', '/my/settlements'],
        ['내 구직 글', '/my/seeker-posts'],
      ],
    ],
    [
      '/my/jobs',
      '공고 관리',
      [
        ['내 공고', '/my/jobs'],
        ['공고 등록', '/jobs/new'],
        ['작업자 찾기', '/seekers'],
        ['다시 부르기', '/my/favorites'],
        ['보낼 정산', '/my/settlements?as=POSTER'],
      ],
    ],
  ])(
    '(ID 없음) Given 회원이 %s, When 렌더, Then %s가 현재 메뉴이고 갈래 탭에 그 묶음의 경로가 모두 있다',
    async (path, section, tabs) => {
      enter(path, 'USER');

      const nav = await menu('하위 메뉴');
      expect(linksOf(nav)).toEqual(tabs);
      expect(currentsOf(nav)).toEqual([[tabs[0]?.[0], 'page']]);
      expect(currentsOf(await menu('주 메뉴'))).toEqual([[section, 'page']]);
    },
  );

  it.each([
    ['/my/jobs/3/applicants', '공고 관리', [['내 공고', 'true']]],
    ['/my/applications/3/attendance', '공고 관리', []],
    ['/jobs/3/edit', '공고 관리', []],
    ['/my/settlements', '내 일정', [['정산', 'page']]],
    ['/my/settlements?as=POSTER', '공고 관리', [['보낼 정산', 'page']]],
    ['/seekers/new', '내 일정', []],
    ['/seekers/3', '공고 관리', [['작업자 찾기', 'true']]],
  ])('(ID 없음) Given 회원이 %s, When 렌더, Then 현재 메뉴가 %s다', async (path, section, tabs) => {
    enter(path, 'USER');

    expect(currentsOf(await menu('하위 메뉴'))).toEqual(tabs);
    expect(currentsOf(await menu('주 메뉴'))).toEqual([[section, 'true']]);
  });

  it('(ID 없음) Given 회원이 /my, When 렌더, Then 이름 버튼이 현재 위치이고 갈래 탭에 내 정보, 알림, 내 신고가 있다', async () => {
    enter('/my', 'USER');

    const tabs = await menu('하위 메뉴');
    expect(tabs.getAllByRole('link').map((link) => link.getAttribute('href'))).toEqual([
      '/my',
      '/my/notifications',
      '/my/reports',
    ]);
    expect(tabs.getByRole('link', { name: '내 정보' })).toHaveAttribute('aria-current', 'page');
    expect(await tabs.findByText('2')).toBeVisible();
    expect((await menu('주 메뉴')).getByRole('button', { name: '김농부' })).toHaveAttribute(
      'aria-current',
      'true',
    );
  });

  it.each(['/my/notifications', '/my/reports'])(
    '(ID 없음) Given 회원이 %s, When 렌더, Then 이름 버튼이 현재 위치다',
    async (path) => {
      enter(path, 'USER');

      expect(
        await (await menu('주 메뉴')).findByRole('button', { name: '김농부' }),
      ).toHaveAttribute('aria-current', 'true');
    },
  );

  it('(ID 없음) Given 회원, When 이름 버튼을 누름, Then 메뉴에 내 정보, 내 신고, 로그아웃이 있고 누르면 이동한다', async () => {
    enter('/jobs', 'USER');

    const items = await openNameMenu('김농부');
    expect(items.getAllByRole('menuitem').map((item) => item.textContent)).toEqual([
      '내 정보',
      '내 신고',
      '로그아웃',
    ]);
    await userEvent.click(items.getByRole('menuitem', { name: '내 신고' }));
    await waitFor(() => expect(currentLocation()).toBe('/my/reports'));
  });

  it('(ID 없음) Given 관리자, When 이름 버튼을 누름, Then 메뉴 항목이 관리자 화면, 내 정보, 로그아웃뿐이고 관리자 화면을 고르면 /admin이다', async () => {
    enter('/my', 'ADMIN');

    const items = await openNameMenu('관리자');
    expect(items.getAllByRole('menuitem').map((item) => item.textContent)).toEqual([
      '관리자 화면',
      '내 정보',
      '로그아웃',
    ]);
    expect((await menu('주 메뉴')).getByRole('button', { name: '관리자' })).toHaveAttribute(
      'aria-current',
      'true',
    );
    expect(linksOf(await menu('주 메뉴'))).toEqual([['farmlink', '/']]);
    expect(screen.queryByRole('navigation', { name: '하위 메뉴' })).not.toBeInTheDocument();
    await userEvent.click(items.getByRole('menuitem', { name: '관리자 화면' }));
    await waitFor(() => expect(currentLocation()).toBe('/admin'));
  });

  it('(ID 없음) Given 좁은 화면의 회원이 /my/offers, When 렌더, Then 아래 메뉴가 일자리, 내 일정, 공고 관리, 내 정보이고 내 일정이 현재 메뉴다', async () => {
    narrowScreen();
    enter('/my/offers', 'USER');

    const nav = await menu('아래 메뉴');
    expect(linksOf(nav)).toEqual([
      ['일자리', '/jobs'],
      ['내 일정', '/my/applications'],
      ['공고 관리', '/my/jobs'],
      ['내 정보', '/my'],
    ]);
    expect(currentsOf(nav)).toEqual([['내 일정', 'true']]);
    const top = await menu('주 메뉴');
    expect(top.queryByRole('link', { name: '일자리' })).not.toBeInTheDocument();
    expect(top.getByRole('link', { name: /^알림/ })).toBeVisible();
    expect(top.getByRole('button', { name: '김농부' })).toBeVisible();
  });

  it('(ID 없음) Given 넓은 화면의 회원, When 렌더, Then 아래 메뉴가 없다', async () => {
    enter('/jobs', 'USER');

    await (await menu('주 메뉴')).findByRole('link', { name: '내 일정' });
    expect(screen.queryByRole('navigation', { name: '아래 메뉴' })).not.toBeInTheDocument();
  });
});
