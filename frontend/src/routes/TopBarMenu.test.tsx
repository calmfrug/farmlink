import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { currentLocation, renderAt, type Session } from '../testing/session';
import { AstryxProviders } from './AstryxProviders';
import { AppLayout } from './AppLayout';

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
  return renderAt({ path, session, routes });
}

function narrowScreen() {
  HTMLDialogElement.prototype.showModal = function showModal() {
    this.setAttribute('open', '');
  };
  HTMLDialogElement.prototype.close = function close() {
    this.removeAttribute('open');
  };
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: true,
    media: query,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }));
}

async function bar() {
  return within(await screen.findByRole('navigation', { name: '주 메뉴' }));
}

async function openNameMenu(name: string) {
  await userEvent.click(await (await bar()).findByRole('button', { name }));
  return within(await screen.findByRole('menu'));
}

const NAME_MENU = [
  '내 지원',
  '받은 제안',
  '내 구직 글',
  '내 공고',
  '다시 부르기',
  '정산',
  '내 신고',
  '마이페이지',
  '로그아웃',
];

describe('상단 바 이름 메뉴', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given USER, When 상단 바 렌더, Then 바에 일자리 찾기, 작업자 찾기, 공고 등록, 알림, 이름 버튼이 있고 내 공고·내 지원·정산 링크는 바에 없다', async () => {
    enter('/jobs', 'USER');

    const nav = await bar();
    expect(await nav.findByRole('link', { name: '일자리 찾기' })).toBeVisible();
    expect(nav.getByRole('link', { name: '작업자 찾기' })).toBeVisible();
    expect(nav.getByRole('link', { name: '공고 등록' })).toBeVisible();
    expect(nav.getByRole('link', { name: /^알림/ })).toBeVisible();
    expect(nav.getByRole('button', { name: '김농부' })).toBeVisible();
    for (const name of ['내 공고', '내 지원', '정산']) {
      expect(nav.queryByRole('link', { name })).not.toBeInTheDocument();
    }
  });

  it('(ID 없음) Given USER, When 이름 버튼을 누름, Then 메뉴에 내 지원, 받은 제안, 내 구직 글, 내 공고, 정산, 내 신고, 마이페이지, 로그아웃이 이 순서로 있다', async () => {
    enter('/jobs', 'USER');

    const menu = await openNameMenu('김농부');

    expect(menu.getAllByRole('menuitem').map((item) => item.textContent)).toEqual(NAME_MENU);
    expect(menu.getByText('일 찾기')).toBeVisible();
    expect(menu.getByText('일손 구하기')).toBeVisible();
  });

  it('[SEK-06] Given 구인자로 로그인, When 이름 메뉴를 염, Then "일손 구하기" 묶음에 "다시 부르기" 링크가 있다 (Vitest)', async () => {
    enter('/jobs', 'USER');

    const menu = await openNameMenu('김농부');
    const item = menu.getByRole('menuitem', { name: '다시 부르기' });
    expect(item).toBeVisible();
    await userEvent.click(item);
    await waitFor(() => expect(currentLocation()).toBe('/my/favorites'));
  });

  it('(ID 없음) Given USER가 이름 메뉴의 [내 공고]를 누름, When 이동, Then /my/jobs로 가고 이름 버튼이 현재 위치다', async () => {
    enter('/jobs', 'USER');

    await userEvent.click(
      (await openNameMenu('김농부')).getByRole('menuitem', { name: '내 공고' }),
    );

    expect((await bar()).getByRole('button', { name: '김농부' })).toHaveAttribute(
      'aria-current',
      'true',
    );
  });

  it('(ID 없음) Given USER가 /my/jobs, When 렌더, Then 이름 버튼이 aria-current="true"이고 일자리 찾기 링크는 현재 위치가 아니다', async () => {
    enter('/my/jobs', 'USER');

    const nav = await bar();
    expect(await nav.findByRole('button', { name: '김농부' })).toHaveAttribute(
      'aria-current',
      'true',
    );
    expect(nav.getByRole('link', { name: '일자리 찾기' })).not.toHaveAttribute('aria-current');
  });

  it('(ID 없음) Given USER가 /jobs, When 렌더, Then 일자리 찾기 링크가 aria-current="page"이고 이름 버튼은 현재 위치가 아니다', async () => {
    enter('/jobs', 'USER');

    const nav = await bar();
    expect(await nav.findByRole('link', { name: '일자리 찾기' })).toHaveAttribute(
      'aria-current',
      'page',
    );
    expect(nav.getByRole('button', { name: '김농부' })).not.toHaveAttribute('aria-current');
  });

  it('(ID 없음) Given ADMIN, When 이름 버튼을 누름, Then 메뉴 항목이 마이페이지와 로그아웃뿐이다', async () => {
    enter('/admin', 'ADMIN');

    const menu = await openNameMenu('관리자');

    expect(menu.getAllByRole('menuitem').map((item) => item.textContent)).toEqual([
      '마이페이지',
      '로그아웃',
    ]);
  });

  it('(ID 없음) Given USER, When [메뉴]를 누름, Then aria-expanded="true"이고 세로 목록에 바와 이름 메뉴의 항목이 모두 있다', async () => {
    narrowScreen();
    enter('/jobs', 'USER');

    const toggle = await (await bar()).findByRole('button', { name: '메뉴' });
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    await userEvent.click(toggle);

    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    const list = within(screen.getByRole('navigation', { name: '전체 메뉴' }));
    expect(list.getAllByRole('link').map((item) => item.textContent)).toEqual([
      '일자리 찾기',
      '작업자 찾기',
      '공고 등록',
      ...NAME_MENU.slice(0, -1),
    ]);
    expect(list.getByText('일 찾기')).toBeVisible();
    expect(list.getByText('일손 구하기')).toBeVisible();
    expect(list.getByText('로그아웃')).toBeVisible();
  });

  it('(ID 없음) Given 좁은 화면의 USER, When 상단 바 렌더, Then 바에는 알림과 [메뉴]만 있고 이름 버튼은 없다', async () => {
    narrowScreen();
    enter('/jobs', 'USER');

    const nav = await bar();
    expect(await nav.findByRole('button', { name: '메뉴' })).toBeVisible();
    expect(await nav.findByRole('link', { name: /^알림/ })).toBeVisible();
    expect(nav.queryByRole('button', { name: '김농부' })).not.toBeInTheDocument();
    expect(nav.queryByRole('link', { name: '일자리 찾기' })).not.toBeInTheDocument();
  });

  it('(ID 없음) Given [메뉴]가 열린 USER가 /my/jobs, When 렌더, Then 세로 목록의 내 공고 행만 aria-current="page"다', async () => {
    narrowScreen();
    enter('/my/jobs', 'USER');

    await userEvent.click(await (await bar()).findByRole('button', { name: '메뉴' }));

    const list = within(screen.getByRole('navigation', { name: '전체 메뉴' }));
    expect(list.getByRole('link', { name: '내 공고' })).toHaveAttribute('aria-current', 'page');
    expect(list.getByRole('link', { name: '내 지원' })).not.toHaveAttribute('aria-current');
  });

  it('(ID 없음) Given [메뉴]가 열린 USER, When 세로 목록의 링크를 눌러 이동, Then 세로 목록이 닫히고 [메뉴]는 aria-expanded="false"다', async () => {
    narrowScreen();
    enter('/jobs', 'USER');
    const toggle = await (await bar()).findByRole('button', { name: '메뉴' });
    await userEvent.click(toggle);

    await userEvent.click(
      within(screen.getByRole('navigation', { name: '전체 메뉴' })).getByRole('link', {
        name: '내 지원',
      }),
    );

    await waitFor(() => expect(toggle).toHaveAttribute('aria-expanded', 'false'));
    await waitFor(() =>
      expect(screen.queryByRole('navigation', { name: '전체 메뉴' })).not.toBeInTheDocument(),
    );
  });
});
