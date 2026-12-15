import { act, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { json, renderAt, requestsOf } from '../../testing/session';
import { AppRoutes } from '../../routes/AppRoutes';

const HERO_TITLE = '일손이 필요한 농가와 일하고 싶은 사람을 잇다';

async function renderLanding() {
  const rendered = renderAt({ path: '/', session: 'guest', routes: <AppRoutes /> });
  const heading = await screen.findByRole('heading', { level: 1 });
  return { ...rendered, heading };
}

function stubIntersectionObserver() {
  const observed: Element[] = [];
  vi.stubGlobal(
    'IntersectionObserver',
    class {
      observe(element: Element) {
        observed.push(element);
      }
      unobserve() {}
      disconnect() {}
    },
  );
  return observed;
}

function stubObservers() {
  const observers: FakeObserver[] = [];
  class FakeObserver implements IntersectionObserver {
    readonly root = null;
    readonly rootMargin = '';
    readonly scrollMargin = '';
    readonly thresholds: readonly number[] = [];
    target: Element | null = null;
    disconnected = false;
    constructor(private readonly callback: IntersectionObserverCallback) {
      observers.push(this);
    }
    observe(target: Element) {
      this.target = target;
    }
    unobserve() {}
    disconnect() {
      this.disconnected = true;
    }
    takeRecords() {
      return [];
    }
    fire(isIntersecting: boolean) {
      const { target } = this;
      if (target === null) {
        return;
      }
      const rect = target.getBoundingClientRect();
      act(() =>
        this.callback(
          [
            {
              target,
              isIntersecting,
              intersectionRatio: isIntersecting ? 1 : 0,
              time: 0,
              rootBounds: null,
              boundingClientRect: rect,
              intersectionRect: rect,
            },
          ],
          this,
        ),
      );
    }
  }
  vi.stubGlobal('IntersectionObserver', FakeObserver);
  return observers;
}

function hiddenWrappers(main: HTMLElement) {
  return Array.from(main.querySelectorAll<HTMLElement>('*')).filter(
    (node) => node.style.opacity === '0',
  );
}

function stubReducedMotion(isReduced: boolean) {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: isReduced && query.includes('prefers-reduced-motion'),
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
}

function stubNarrowScreen() {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: query.includes('max-width'),
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
}

function hiddenAncestors(main: HTMLElement) {
  const found = new Set<HTMLElement>();
  for (const preview of main.querySelectorAll('[aria-hidden="true"]')) {
    for (
      let node = preview.parentElement;
      node !== null && node !== main;
      node = node.parentElement
    ) {
      if (node.style.opacity === '0') {
        found.add(node);
      }
    }
  }
  return found;
}

describe('LandingPage', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given me가 401, When / 렌더, Then h1과 상단 바 비로그인 메뉴가 보인다', async () => {
    const { heading } = await renderLanding();

    expect(heading).toHaveTextContent(HERO_TITLE);
    const nav = await screen.findByRole('navigation', { name: '주 메뉴' });
    await waitFor(() =>
      expect(Array.from(nav.querySelectorAll('a'), (a) => a.textContent)).toEqual([
        'farmlink',
        '일자리 찾기',
        '로그인',
        '가입',
      ]),
    );
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then 주 버튼은 공고 둘러보기와 마지막 안내의 가입하기이고 이동 링크가 4.1 표대로다', async () => {
    await renderLanding();
    const main = screen.getByRole('main');

    const hero = within(screen.getByRole('region', { name: '첫 화면' }));
    const browse = hero.getByRole('link', { name: '공고 둘러보기' });
    expect(browse).toHaveAttribute('href', '/jobs');
    const signups = within(main).getAllByRole('link', { name: '가입하기' });
    expect(signups.map((link) => link.getAttribute('href'))).toEqual(['/signup', '/signup']);
    expect(hero.getAllByRole('link').map((link) => link.textContent)).toEqual([
      '공고 둘러보기',
      '가입하기',
    ]);
    const closing = within(screen.getByRole('region', { name: /일손을 구하거나/ }));
    expect(closing.getAllByRole('link').map((link) => link.textContent)).toEqual(['가입하기']);
    expect(browse).toHaveAttribute('data-variant', 'primary');
    expect(hero.getByRole('link', { name: '가입하기' })).toHaveAttribute(
      'data-variant',
      'secondary',
    );
    expect(closing.getByRole('link', { name: '가입하기' })).toHaveAttribute(
      'data-variant',
      'primary',
    );
    expect(within(main).queryAllByRole('button')).toEqual([]);
    expect(within(main).queryByRole('link', { name: '로그인' })).toBeNull();
    for (const preview of main.querySelectorAll('[aria-hidden="true"]')) {
      expect(preview.querySelector('a, button')).toBeNull();
    }
  });

  it('(ID 없음) Given me가 401, When / 렌더, Then 히어로 h1과 섹션 h2가 4.1 문구와 순서대로다', async () => {
    const { heading } = await renderLanding();

    expect(heading.textContent?.replace(/\s+/g, ' ').trim()).toBe(HERO_TITLE);
    const titles = screen
      .getAllByRole('heading', { level: 2 })
      .map((title) => title.textContent?.replace(/\s+/g, ' ').trim());
    expect(titles).toEqual([
      '공고는 바로 게시',
      '가까운 농가 일을 골라 지원',
      '일손을 구하거나 일을 찾는다',
    ]);
    const main = screen.getByRole('main');
    for (const text of ['일손 구하기', '일 찾기', '01', '02', '03']) {
      expect(within(main).getByText(text)).toBeInTheDocument();
    }
    const closing = within(screen.getByRole('region', { name: /일손을 구하거나/ }));
    for (const text of ['서로 상생하는 농촌 팜링크가 도와드려요.', '출근 기록', '정산 내역']) {
      expect(closing.getByText(text)).toBeInTheDocument();
    }
    expect(within(main).getByText('화면 속 공고와 금액은 예시예요.')).toBeInTheDocument();
    expect(screen.getByText('farmlink는 포트폴리오용 데모 서비스예요.')).toBeInTheDocument();
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then 구인자 섹션은 공고 등록하기(/jobs/new), 작업자 섹션은 공고 둘러보기(/jobs) 글자 링크를 가진다', async () => {
    await renderLanding();

    const poster = within(screen.getByRole('region', { name: '공고는 바로 게시' }));
    expect(poster.getByRole('link', { name: '공고 등록하기' })).toHaveAttribute(
      'href',
      '/jobs/new',
    );
    const worker = within(screen.getByRole('region', { name: '가까운 농가 일을 골라 지원' }));
    expect(worker.getByRole('link', { name: '공고 둘러보기' })).toHaveAttribute('href', '/jobs');
  });

  it('(ID 없음) Given 넓은 화면, When / 렌더, Then 구인자 섹션 설명 두 문장이 서로 다른 줄이다', async () => {
    await renderLanding();

    const poster = within(screen.getByRole('region', { name: '공고는 바로 게시' }));
    expect(poster.getByText('작업일, 일당, 인원을 적어요.')).toBeInTheDocument();
    expect(poster.getByText('지원자의 평점과 노쇼 기록을 보고 수락해요.')).toBeInTheDocument();
  });

  it('(ID 없음) Given 폭 820px 이하, When / 렌더, Then 히어로 예시 블록에 달력 카드가 있고 공고 카드는 한 번만 있다', async () => {
    stubNarrowScreen();
    await renderLanding();

    const hero = screen.getByRole('region', { name: '첫 화면' });
    expect(hero.querySelector('[aria-hidden="true"]')).toHaveTextContent('2026년 12월');
    expect(within(hero).getByText('1')).toBeInTheDocument();
    expect(within(screen.getByRole('main')).getAllByText('사과 수확 일손 구합니다')).toHaveLength(
      1,
    );
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then 미리보기가 aria-hidden이고 이미지 요소가 없다', async () => {
    await renderLanding();
    const main = screen.getByRole('main');

    const hidden = Array.from(main.querySelectorAll('[aria-hidden="true"]'));
    const text = hidden.map((element) => element.textContent).join(' ');
    for (const label of ['2026년 12월', '모집중', '지원하기', '지원했어요', '신청']) {
      expect(text).toContain(label);
    }
    expect(text).not.toContain('승인 대기');
    expect(main.querySelector('img, picture, video, canvas')).toBeNull();
  });

  it('[JOB-01] Given 랜딩 페이지, When 구인자 섹션, Then 미리보기 배지가 "모집중"이고 "승인 대기"는 없다', async () => {
    await renderLanding();
    const poster = within(screen.getByRole('main'));

    expect(poster.getAllByText('모집중').length).toBeGreaterThan(0);
    expect(poster.queryByText('승인 대기')).not.toBeInTheDocument();
    expect(poster.getByText(/공고는 바로 게시/)).toBeInTheDocument();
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

    expect(heading).toHaveTextContent(HERO_TITLE);
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/$/);
  });

  it('(ID 없음) Given 모션 줄이기 설정이 없다, When 렌더, Then 예시 화면은 보일 때까지 숨겨 두고 관찰한다', async () => {
    stubReducedMotion(false);
    const observed = stubIntersectionObserver();
    await renderLanding();

    const hidden = hiddenAncestors(screen.getByRole('main'));
    expect(hidden.size).toBe(3);
    expect(observed).toEqual(expect.arrayContaining([...hidden]));
  });

  it('(ID 없음) Given 모션 줄이기 설정, When 렌더, Then 기다리지 않고 바로 보이고 관찰하지 않는다', async () => {
    stubReducedMotion(true);
    const observed = stubIntersectionObserver();
    await renderLanding();

    expect(hiddenAncestors(screen.getByRole('main')).size).toBe(0);
    expect(observed).toEqual([]);
  });

  it('(ID 없음) Given IntersectionObserver가 없는 환경, When 렌더, Then 모든 구간이 처음부터 보인다', async () => {
    stubReducedMotion(false);
    vi.stubGlobal('IntersectionObserver', undefined);
    await renderLanding();

    const main = screen.getByRole('main');
    expect(hiddenWrappers(main)).toHaveLength(0);
    for (const heading of within(main).getAllByRole('heading', { level: 2 })) {
      expect(heading).toBeVisible();
    }
    expect(within(main).getAllByRole('link', { name: '공고 둘러보기' })[0]).toBeVisible();
  });

  it('(ID 없음) Given 모션이 켜진 환경, When 구간이 화면에 들어오면, Then 그 구간만 한 번 보이고 관찰을 끊는다', async () => {
    stubReducedMotion(false);
    const observers = stubObservers();
    await renderLanding();
    const main = screen.getByRole('main');

    const wrappers = hiddenWrappers(main);
    expect(wrappers).toHaveLength(7);
    expect(observers.map((observer) => observer.target)).toEqual(wrappers);
    const real = wrappers.filter(
      (wrapper) => wrapper.querySelector('[aria-hidden="true"]') === null,
    );
    expect(real.length).toBeGreaterThan(0);
    expect(real.some((wrapper) => wrapper.querySelector('a') !== null)).toBe(true);

    observers[0]?.fire(false);
    expect(observers[0]?.disconnected).toBe(false);
    expect(hiddenWrappers(main)).toHaveLength(7);

    for (const observer of observers) {
      observer.fire(true);
    }

    await waitFor(() => expect(hiddenWrappers(main)).toHaveLength(0));
    expect(observers.every((observer) => observer.disconnected)).toBe(true);
    for (const wrapper of wrappers) {
      expect(wrapper).toBeVisible();
    }
    for (const link of real.flatMap((wrapper) => Array.from(wrapper.querySelectorAll('a')))) {
      expect(link).toBeVisible();
    }
  });
});
