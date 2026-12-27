import { cleanup, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { currentLocation, renderAt, type Session } from '../testing/session';
import { AppRoutes } from './AppRoutes';

function enter(path: string, session: Session) {
  renderAt({ path, session, routes: <AppRoutes /> });
}

function itemsOf(nav: HTMLElement): string[] {
  return Array.from(
    nav.querySelectorAll('a, button'),
    (item) => item.getAttribute('aria-label') ?? item.textContent,
  ).filter((text) => text !== 'farmlink');
}

describe('AppRoutes', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it.each<[Session, string[]]>([
    ['USER', ['일자리', '내 일정', '공고 관리', '알림', '김농부']],
    ['ADMIN', ['관리자']],
  ])(
    '(ID 없음) Given %s, When / 진입, Then 이동하지 않고 랜딩을 다른 화면과 같은 상단 바 %j로 그리고 가입하기와 [내 화면으로]가 없다',
    async (session, menu) => {
      enter('/', session);

      expect(await screen.findByRole('heading', { level: 1 })).toBeVisible();
      const nav = await screen.findByRole('navigation', { name: '주 메뉴' });
      await waitFor(() => expect(itemsOf(nav)).toEqual(menu));
      expect(currentLocation()).toBe('/');
      const main = within(screen.getByRole('main'));
      expect(main.queryByRole('link', { name: '가입하기' })).toBeNull();
      expect(main.queryByRole('link', { name: '내 화면으로' })).toBeNull();
    },
  );

  it('(ID 없음) Given USER, When /admin/members 진입, Then 상단 바와 권한 없음 화면이 보이고 관리자 사이드바는 없다', async () => {
    enter('/admin/members', 'USER');

    expect(await screen.findByRole('heading', { name: '접근 권한이 없어요.' })).toBeVisible();
    expect(screen.getByRole('link', { name: 'farmlink' })).toBeVisible();
    expect(screen.getByRole('navigation', { name: '주 메뉴' })).toBeVisible();
    expect(screen.queryByRole('navigation', { name: '관리자 메뉴' })).toBeNull();
  });

  it('(ID 없음) Given guest, When / 진입, Then 이동하지 않고 랜딩을 그린다', async () => {
    enter('/', 'guest');

    expect(await screen.findByRole('heading', { level: 1 })).toBeVisible();
    expect(currentLocation()).toBe('/');
  });

  it('[JOB-03] Given 아직 받지 않은 화면, When /jobs 진입, Then 화면이 뜰 때까지만 푸터를 숨길 표시가 있다', async () => {
    enter('/jobs', 'guest');

    const main = screen.getByRole('main');
    expect(main.querySelector('.screen-loading')).toBeInTheDocument();

    expect(await screen.findByRole('region', { name: '공고 목록' })).toBeVisible();
    expect(main.querySelector('.screen-loading')).toBeNull();
  });

  it('(ID 없음) Given 없는 경로, When 진입, Then "페이지를 찾을 수 없어요."와 /jobs 링크다', async () => {
    enter('/no-such-page', 'guest');

    const heading = await screen.findByRole('heading', { name: '페이지를 찾을 수 없어요.' });

    expect(heading).toBeVisible();
    expect(within(screen.getByRole('main')).getByRole('link')).toHaveAttribute('href', '/jobs');
  });

  it.each<[Session, string, string[]]>([
    ['guest', '/jobs', ['일자리', '로그인', '가입']],
    ['USER', '/jobs', ['일자리', '내 일정', '공고 관리', '알림', '김농부']],
    ['ADMIN', '/admin', ['관리자']],
  ])(
    '(ID 없음) Given %s, When 레이아웃 렌더, Then 상단 바 항목이 6절 "라우트 가드"의 상단 바 메뉴와 같다',
    async (_session, path, expected) => {
      enter(path, _session);

      const nav = await screen.findByRole('navigation', { name: '주 메뉴' });

      await waitFor(() => expect(itemsOf(nav)).toEqual(expected));
    },
  );

  it('(ID 없음) Given ADMIN, When 관리자 레이아웃 렌더, Then 관리자 사이드바가 6절 "라우트 가드"의 관리자 메뉴 순서로 보인다', async () => {
    enter('/admin', 'ADMIN');

    const sidebar = await screen.findByRole('navigation', { name: '관리자 메뉴' });

    expect(itemsOf(sidebar)).toEqual([
      '대시보드',
      '신고',
      '출근 이의',
      '회원',
      '공고',
      '구직 글',
      '차단',
      '배치',
      '외부 알림',
      '공통코드',
      '접근 기록',
    ]);
    expect(within(sidebar).getByRole('link', { name: '대시보드' })).toHaveAttribute(
      'aria-current',
      'page',
    );
  });

  it('[PRV-05] Given 일반회원 로그인, When /admin/access-logs 접근, Then 권한 없음 화면이다. 관리자 메뉴에는 "접근 기록" 항목이 관리자에게만 보인다', async () => {
    enter('/admin/access-logs', 'ADMIN');
    const sidebar = await screen.findByRole('navigation', { name: '관리자 메뉴' });
    expect(within(sidebar).getByRole('link', { name: '접근 기록' })).toHaveAttribute(
      'href',
      '/admin/access-logs',
    );

    cleanup();
    vi.unstubAllGlobals();
    enter('/admin/access-logs', 'USER');

    expect(await screen.findByRole('heading', { name: '접근 권한이 없어요.' })).toBeVisible();
    expect(screen.queryByRole('navigation', { name: '관리자 메뉴' })).toBeNull();
    expect(screen.queryByRole('link', { name: '접근 기록' })).toBeNull();
  });

  it('(ID 없음) Given 좁은 화면의 ADMIN, When 관리자 레이아웃 렌더, Then 사이드바는 열기 버튼 뒤로 접힌다', async () => {
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: true,
      media: query,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    }));
    enter('/admin', 'ADMIN');

    expect(await screen.findByRole('button', { name: '메뉴' })).toBeVisible();
    expect(screen.queryByRole('navigation', { name: '관리자 메뉴' })).not.toBeInTheDocument();
  });

  it.each<Session>(['guest', 'USER'])(
    '(ID 없음) Given %s, When 일반 레이아웃 렌더, Then 관리자 사이드바가 없다',
    async (session) => {
      enter('/jobs', session);

      await screen.findByRole('navigation', { name: '주 메뉴' });

      expect(screen.queryByRole('navigation', { name: '관리자 메뉴' })).not.toBeInTheDocument();
    },
  );
});
