import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { json, renderAt, requestsOf } from '../../testing/session';
import { AppRoutes } from '../../routes/AppRoutes';

const HERO_TITLE = '일손이 필요한 농가와 일하고 싶은 사람을 이어요';

type FakeObserver = {
  callback: IntersectionObserverCallback;
  instance: IntersectionObserver;
  targets: Set<Element>;
};

function stubMotion({ reduce }: { reduce: boolean }) {
  const observers: FakeObserver[] = [];
  class FakeIntersectionObserver implements IntersectionObserver {
    readonly root = null;
    readonly rootMargin = '';
    readonly scrollMargin = '';
    readonly thresholds: readonly number[] = [];
    private readonly targets = new Set<Element>();
    constructor(callback: IntersectionObserverCallback) {
      observers.push({ callback, instance: this, targets: this.targets });
    }
    observe = (target: Element) => void this.targets.add(target);
    unobserve = (target: Element) => void this.targets.delete(target);
    disconnect = () => this.targets.clear();
    takeRecords = () => [];
  }
  vi.stubGlobal('IntersectionObserver', FakeIntersectionObserver);
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: reduce && query.includes('prefers-reduced-motion'),
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
  return {
    observers,
    reveal: () =>
      act(() => {
        for (const observer of observers) {
          const entries = Array.from(observer.targets, (target) => ({
            target,
            isIntersecting: true,
            intersectionRatio: 1,
            time: 0,
            rootBounds: null,
            boundingClientRect: target.getBoundingClientRect(),
            intersectionRect: target.getBoundingClientRect(),
          }));
          observer.callback(entries, observer.instance);
        }
      }),
  };
}

function stubFinePointer() {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: query.includes('hover: hover') || query.includes('min-width'),
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
}

function hiddenElements() {
  return document.querySelectorAll('[data-reveal="hidden"]');
}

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

    expect(heading).toHaveTextContent(HERO_TITLE);
    const nav = await screen.findByRole('navigation', { name: '주 메뉴' });
    await waitFor(() =>
      expect(Array.from(nav.querySelectorAll('a'), (a) => a.textContent)).toEqual([
        '공고 검색',
        '로그인',
        '가입',
      ]),
    );
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then 주 버튼은 공고 둘러보기와 마지막 안내의 가입하기이고 이동 링크가 4.1 표대로다', async () => {
    await renderLanding();
    const main = screen.getByRole('main');

    const browse = within(main).getByRole('link', { name: '공고 둘러보기' });
    expect(browse).toHaveAttribute('href', '/jobs');
    const signups = within(main).getAllByRole('link', { name: '가입하기' });
    expect(signups.map((link) => link.getAttribute('href'))).toEqual(['/signup', '/signup']);
    const hero = within(screen.getByRole('region', { name: '첫 화면' }));
    expect(hero.getAllByRole('link').map((link) => link.textContent)).toEqual([
      '공고 둘러보기',
      '가입하기',
    ]);
    const closing = within(screen.getByRole('region', { name: /이번 주 일손/ }));
    expect(closing.getAllByRole('link').map((link) => link.textContent)).toEqual(['가입하기']);
    const filled = 'seed-action-button--variant_brandSolid';
    const outline = 'seed-action-button--variant_neutralOutline';
    expect(browse).toHaveClass(filled);
    expect(browse).not.toHaveClass(outline);
    expect(hero.getByRole('link', { name: '가입하기' })).toHaveClass(outline);
    expect(hero.getByRole('link', { name: '가입하기' })).not.toHaveClass(filled);
    expect(closing.getByRole('link', { name: '가입하기' })).toHaveClass(filled);
    expect(closing.getByRole('link', { name: '가입하기' })).not.toHaveClass(outline);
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
      '날짜만 고르면 공고가 올라가요',
      '가까운 농가 일을 골라서 지원해요',
      '이번 주 일손, 지금 찾아보세요',
    ]);
    const main = screen.getByRole('main');
    for (const text of ['일손 구하기', '일 찾기', '01', '02', '03', '출근 기록', '정산 내역']) {
      expect(within(main).getByText(text)).toBeInTheDocument();
    }
    expect(screen.getByText('farmlink · 포트폴리오용 데모 서비스예요.')).toBeInTheDocument();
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
    expect(document.querySelector('img, picture, svg, video, canvas, [role="img"]')).toBeNull();
  });

  it('[JOB-01] Given 랜딩 페이지, When 구인자 섹션, Then 미리보기 배지가 "모집중"이고 "승인 대기"는 없다', async () => {
    await renderLanding();
    const poster = within(screen.getByRole('main'));

    expect(poster.getAllByText('모집중').length).toBeGreaterThan(0);
    expect(poster.queryByText('승인 대기')).not.toBeInTheDocument();
    expect(poster.getByText(/올리면 바로 게시되고/)).toBeInTheDocument();
  });

  it('(ID 없음) Given prefers-reduced-motion: reduce, When 렌더, Then 요소가 처음부터 보이는 상태다', async () => {
    const motion = stubMotion({ reduce: true });

    await renderLanding();

    expect(hiddenElements()).toHaveLength(0);
    expect(motion.observers).toHaveLength(0);
  });

  it('(ID 없음) Given 모션이 켜진 환경, When 렌더하고 화면에 들어오면, Then 숨겨 뒀다가 한 번만 보이고 관찰을 끊는다', async () => {
    const motion = stubMotion({ reduce: false });

    await renderLanding();
    const total = hiddenElements().length;

    expect(total).toBeGreaterThan(10);
    expect(motion.observers.length).toBeLessThanOrEqual(2);
    expect(motion.observers.flatMap((observer) => Array.from(observer.targets))).toHaveLength(
      total,
    );

    motion.reveal();

    expect(hiddenElements()).toHaveLength(0);
    expect(document.querySelectorAll('[data-reveal="shown"]')).toHaveLength(total);
    expect(motion.observers.flatMap((observer) => Array.from(observer.targets))).toHaveLength(0);
  });

  it('(ID 없음) Given 정밀 포인터와 넓은 화면, When 히어로 위로 마우스가 지나가면, Then 칸이 켜졌다 머문 뒤 꺼지고 애니메이션이 끝나면 사라진다', async () => {
    stubFinePointer();
    await renderLanding();
    const hero = screen.getByRole('region', { name: '첫 화면' });

    fireEvent.mouseMove(hero, { clientX: 120, clientY: 80 });

    const cells = hero.querySelectorAll('[data-trail-cell]');
    expect(cells).toHaveLength(1);
    expect(cells[0]).toHaveAttribute('data-lit', 'true');
    await waitFor(() => expect(cells[0]).toHaveAttribute('data-lit', 'false'));
    fireEvent(cells[0], new Event('webkitAnimationEnd', { bubbles: true }));
    expect(hero.querySelectorAll('[data-trail-cell]')).toHaveLength(0);
  });

  it('(ID 없음) Given 켜진 칸, When 같은 칸 안에서 마우스가 다시 움직이면, Then 칸을 새로 만들지 않고 그대로 켜 둔다', async () => {
    stubFinePointer();
    await renderLanding();
    const hero = screen.getByRole('region', { name: '첫 화면' });
    fireEvent.mouseMove(hero, { clientX: 120, clientY: 80 });
    const first = hero.querySelector('[data-trail-cell]');

    fireEvent.mouseMove(hero, { clientX: 125, clientY: 82 });

    expect(hero.querySelectorAll('[data-trail-cell]')).toHaveLength(1);
    expect(hero.querySelector('[data-trail-cell]')).toBe(first);
    expect(first).toHaveAttribute('data-lit', 'true');
  });

  it('(ID 없음) Given 터치 같은 기본 환경, When 히어로 위로 마우스가 움직여도, Then 칸이 생기지 않는다', async () => {
    await renderLanding();
    const hero = screen.getByRole('region', { name: '첫 화면' });

    fireEvent.mouseMove(hero, { clientX: 120, clientY: 80 });

    expect(hero.querySelectorAll('[data-trail-cell]')).toHaveLength(0);
  });

  it('(ID 없음) Given IntersectionObserver가 없는 환경, When 렌더, Then 요소가 처음부터 보인다', async () => {
    vi.stubGlobal('IntersectionObserver', undefined);

    await renderLanding();

    expect(hiddenElements()).toHaveLength(0);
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
});
