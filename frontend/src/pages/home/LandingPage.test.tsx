import { screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { json, renderAt, requestsOf } from '../../testing/session';
import { AppRoutes } from '../../routes/AppRoutes';

async function renderLanding() {
  const rendered = renderAt({ path: '/', session: 'guest', routes: <AppRoutes /> });
  const heading = await screen.findByRole('heading', { level: 1 });
  return { ...rendered, heading };
}

describe('LandingPage', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given me가 401, When / 렌더, Then h1과 상단 바 비로그인 메뉴가 보인다', async () => {
    const { heading } = await renderLanding();

    expect(heading).toHaveTextContent('일손이 필요한 농가와 일할 사람을 잇습니다');
    const nav = await screen.findByRole('navigation', { name: '주 메뉴' });
    await waitFor(() =>
      expect(Array.from(nav.querySelectorAll('a'), (a) => a.textContent)).toEqual([
        '공고 검색',
        '로그인',
        '가입',
      ]),
    );
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then 이동 링크가 /jobs, /signup, /login을 가리킨다', async () => {
    await renderLanding();
    const main = screen.getByRole('main');

    expect(within(main).getByRole('link', { name: '공고 둘러보기' })).toHaveAttribute(
      'href',
      '/jobs',
    );
    const signups = within(main).getAllByRole('link', { name: '가입하기' });
    expect(signups).toHaveLength(2);
    signups.forEach((link) => expect(link).toHaveAttribute('href', '/signup'));
    expect(within(main).getByRole('link', { name: '로그인' })).toHaveAttribute('href', '/login');
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then h2가 소개 세 개와 마지막 안내 순서다', async () => {
    await renderLanding();

    const titles = screen
      .getAllByRole('heading', { level: 2 })
      .map((heading) => heading.textContent?.replace(/\s+/g, ' ').trim());

    expect(titles).toEqual([
      '작업일만 고르면 공고가 올라갑니다',
      '가까운 농가의 일을 찾아 지원하세요',
      '출근 확인과 정산 기록을 한 곳에서',
      '한 계정으로 시작하세요',
    ]);
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then primary(brandSolid) 링크·버튼은 공고 둘러보기 하나다', async () => {
    await renderLanding();

    const primaries = Array.from(document.querySelectorAll('a, button')).filter((element) =>
      element.classList.contains('seed-action-button--variant_brandSolid'),
    );

    expect(primaries.map((element) => element.textContent)).toEqual(['공고 둘러보기']);
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then 미리보기 세 곳이 aria-hidden이고 상태 배지를 담는다', async () => {
    await renderLanding();

    const previews = Array.from(screen.getByRole('main').querySelectorAll('[aria-hidden="true"]'));

    expect(previews).toHaveLength(3);
    const text = previews.map((preview) => preview.textContent).join(' ');
    for (const label of ['승인 대기', '모집중', '출근', '지급 완료']) {
      expect(text).toContain(label);
    }
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then me와 csrf 밖의 요청을 보내지 않는다', async () => {
    const { fetchMock } = await renderLanding();

    await waitFor(() => expect(requestsOf(fetchMock).length).toBeGreaterThan(0));

    const others = requestsOf(fetchMock).filter(
      (request) => request !== 'GET /api/members/me' && request !== 'GET /api/auth/csrf',
    );
    expect(others).toEqual([]);
  });

  it('(ID 없음) Given 처음 me 조회가 500, When / 렌더, Then /jobs로 이동하지 않고 랜딩을 그린다', async () => {
    renderAt({
      path: '/',
      session: 'guest',
      routes: <AppRoutes />,
      handle: ({ url }) =>
        url === '/api/members/me'
          ? Promise.resolve(json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }))
          : undefined,
    });

    const heading = await screen.findByRole('heading', { level: 1 }, { timeout: 3000 });

    expect(heading).toHaveTextContent('일손이 필요한 농가와 일할 사람을 잇습니다');
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/$/);
  });
});
