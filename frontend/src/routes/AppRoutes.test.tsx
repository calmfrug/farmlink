import { screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { currentLocation, renderAt, type Session } from '../testing/session';
import { AppRoutes } from './AppRoutes';

function enter(path: string, session: Session) {
  renderAt({ path, session, routes: <AppRoutes /> });
}

function itemsOf(nav: HTMLElement): string[] {
  return Array.from(nav.querySelectorAll('a, button'), (item) => item.textContent);
}

describe('AppRoutes', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it.each<[Session, string]>([
    ['USER', '/jobs'],
    ['ADMIN', '/admin'],
  ])('(ID 없음) Given %s, When / 진입, Then %s로 이동한다', async (session, expected) => {
    enter('/', session);

    await waitFor(() => expect(currentLocation()).toBe(expected));
  });

  it('(ID 없음) Given guest, When / 진입, Then 이동하지 않고 랜딩을 그린다', async () => {
    enter('/', 'guest');

    expect(await screen.findByRole('heading', { level: 1 })).toBeVisible();
    expect(currentLocation()).toBe('/');
  });

  it('(ID 없음) Given 없는 경로, When 진입, Then "페이지를 찾을 수 없습니다."와 /jobs 링크다', async () => {
    enter('/no-such-page', 'guest');

    const heading = await screen.findByRole('heading', { name: '페이지를 찾을 수 없습니다.' });

    expect(heading).toBeVisible();
    expect(within(screen.getByRole('main')).getByRole('link')).toHaveAttribute('href', '/jobs');
  });

  it.each<[Session, string, string[]]>([
    ['guest', '/jobs', ['공고 검색', '로그인', '가입']],
    [
      'USER',
      '/jobs',
      [
        '공고 검색',
        '구직자 찾기',
        '공고 등록',
        '내 공고',
        '내 지원',
        '내 구직 글',
        '받은 제안',
        '정산',
        '내 신고',
        '알림',
        '마이페이지',
        '로그아웃',
      ],
    ],
    ['ADMIN', '/admin', ['마이페이지', '로그아웃']],
  ])(
    '(ID 없음) Given %s, When 레이아웃 렌더, Then 상단 바 메뉴가 6절 "라우트 가드" 아래 메뉴 목록과 같다',
    async (_session, path, expected) => {
      enter(path, _session);

      const nav = await screen.findByRole('navigation', { name: '주 메뉴' });

      await waitFor(() => expect(itemsOf(nav)).toEqual(expected));
    },
  );

  it('[APP-04][SEK-05] Given ADMIN, When 관리자 레이아웃 렌더, Then 관리자 사이드바가 6절 "라우트 가드"의 관리자 메뉴 순서로 보인다', async () => {
    enter('/admin', 'ADMIN');

    const sidebar = await screen.findByRole('navigation', { name: '관리자 메뉴' });

    expect(itemsOf(sidebar)).toEqual([
      '대시보드',
      '회원 목록',
      '공고 목록',
      '구직 글 목록',
      '신고 목록',
      '출근 이의 목록',
      '차단 목록',
      '공통코드',
      '배치',
    ]);
    expect(within(sidebar).getByRole('link', { name: '대시보드' })).toHaveAttribute(
      'aria-current',
      'page',
    );
  });

  it('(ID 없음) Given ADMIN, When 관리자 레이아웃 렌더, Then 사이드바의 너비·높이·sticky는 sm 이상에만 걸려 모바일에서 1열로 접힌다', async () => {
    enter('/admin', 'ADMIN');

    const sidebar = await screen.findByRole('complementary');

    expect(sidebar).toHaveClass(
      'sm:sticky',
      'sm:top-[4.5rem]',
      'sm:h-[calc(100vh-5rem)]',
      'sm:w-56',
    );
    const unprefixed = ['sticky', 'top-[4.5rem]', 'h-[calc(100vh-5rem)]', 'w-56'];
    expect(sidebar.className.split(' ').filter((name) => unprefixed.includes(name))).toEqual([]);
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
