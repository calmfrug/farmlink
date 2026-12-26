import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { ApiHandler } from '../../testing/session';
import {
  hasQuery,
  type ErrorBody,
  currentLocation,
  json,
  renderAt,
  requestsOf,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import { AppRoutes } from '../../routes/AppRoutes';
import { pickOption } from '../jobs/testHelpers';
import type { components } from '../../api/schema';
import { codeItem } from '../../testing/codes';

const HERO_TITLE = '농가 일자리 찾기';

const REGION_CODES = [
  codeItem('REGION', '47', '경북'),
] satisfies components['schemas']['CodeItem'][];
const CROP_CODES = [
  codeItem('CROP', 'FRUIT', '과수'),
] satisfies components['schemas']['CodeItem'][];
const WORK_TYPE_CODES = [
  codeItem('WORK_TYPE', 'HARVEST', '수확'),
] satisfies components['schemas']['CodeItem'][];

function openJob(overrides: Partial<components['schemas']['JobSummary']> = {}) {
  return {
    id: 101,
    title: '사과 수확 일손 구합니다',
    regionCode: '47',
    regionName: '경북',
    cropCode: 'FRUIT',
    cropName: '과수',
    workTypeCode: 'HARVEST',
    workTypeName: '수확',
    workDetail: '사과 수확',
    firstWorkDate: '2026-12-19',
    lastWorkDate: '2026-12-21',
    workDayCount: 3,
    dailyWage: 130000,
    startTime: '08:00',
    restMinutes: 0,
    headcount: 3,
    remainingHeadcount: 2,
    status: 'OPEN',
    posterId: 12,
    posterName: '김농부',
    posterGradeCode: 'GOOD',
    posterAvgRating: 4.6,
    thumbnailFileId: 55,
    createdAt: '2026-12-10T09:40:00+09:00',
    ...overrides,
  } satisfies components['schemas']['JobSummary'];
}

function page<T>(content: readonly T[]) {
  return {
    content: [...content],
    page: 0,
    size: 10,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
  };
}

const ERROR_BODY = { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] } satisfies ErrorBody;

type HandlerOptions = {
  jobs?: components['schemas']['JobSummary'][];
  jobsStatus?: number;
  codesStatus?: number;
};

function landingHandler({
  jobs = [openJob()],
  jobsStatus = 200,
  codesStatus = 200,
}: HandlerOptions = {}): ApiHandler {
  return ({ method, url }) => {
    if (method !== 'GET') {
      return undefined;
    }
    if (url === '/api/codes/REGION') {
      return Promise.resolve(
        codesStatus === 200 ? json(200, REGION_CODES) : json(codesStatus, ERROR_BODY),
      );
    }
    if (url === '/api/codes/CROP') {
      return Promise.resolve(
        codesStatus === 200 ? json(200, CROP_CODES) : json(codesStatus, ERROR_BODY),
      );
    }
    if (url === '/api/codes/WORK_TYPE') {
      return Promise.resolve(json(200, WORK_TYPE_CODES));
    }
    if (hasQuery(url, '/api/jobs')) {
      return Promise.resolve(
        jobsStatus === 200 ? json(200, page(jobs)) : json(jobsStatus, ERROR_BODY),
      );
    }
    return undefined;
  };
}

async function renderLanding(options: HandlerOptions = {}) {
  const rendered = renderAt({
    path: '/',
    session: 'guest',
    routes: <AppRoutes />,
    handle: landingHandler(options),
  });
  const heading = await screen.findByRole('heading', { level: 1 });
  return { ...rendered, heading };
}

function listItemOf(link: HTMLElement): HTMLElement {
  const item = link.closest('li');
  if (!(item instanceof HTMLElement)) {
    throw new Error('공고 링크가 목록 항목 안에 없습니다.');
  }
  return item;
}

function jobLinksIn(region: HTMLElement): string[] {
  return within(region)
    .getAllByRole('link')
    .map((link) => link.getAttribute('href') ?? '')
    .filter((href) => href.startsWith('/jobs/'));
}

describe('LandingPage', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-17T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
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

  it('(ID 없음) Given 랜딩, When 렌더, Then 4.1 문구와 h2 순서대로이고 주 버튼은 [공고 찾기] 하나다', async () => {
    await renderLanding();
    const main = screen.getByRole('main');
    await screen.findByRole('link', { name: '사과 수확 일손 구합니다' });

    expect(screen.getByRole('search', { name: '공고 찾기' })).toBeVisible();
    const titles = screen
      .getAllByRole('heading', { level: 2 })
      .map((title) => title.textContent?.replace(/\s+/g, ' ').trim());
    expect(titles).toEqual([
      '곧 시작하는 일자리',
      '12월은 감귤과 딸기 철',
      '출근한 날만큼 정산',
      '일손 구하기',
    ]);
    const jobs = within(screen.getByRole('region', { name: '곧 시작하는 일자리' }));
    expect(jobs.getByRole('link', { name: '전체 공고' })).toHaveAttribute('href', '/jobs');
    const calendar = within(screen.getByRole('region', { name: '12월은 감귤과 딸기 철' }));
    expect(calendar.getByText('작물을 누르면 공고가 나와요.')).toBeVisible();
    expect(calendar.getByText('지역과 품종마다 시기가 달라요. (농촌진흥청 자료)')).toBeVisible();
    const work = within(screen.getByRole('region', { name: '출근한 날만큼 정산' }));
    expect(work.getByText('예시 화면이에요.')).toBeVisible();
    const poster = within(screen.getByRole('region', { name: '일손 구하기' }));
    expect(poster.getByText('등록한 공고는 바로 올라가요.')).toBeVisible();
    const register = poster.getByRole('link', { name: '공고 등록하기' });
    expect(register).toHaveAttribute('href', '/jobs/new');
    expect(register).not.toHaveAttribute('data-variant', 'primary');
    expect(screen.getByText('포트폴리오로 만든 데모예요.')).toBeVisible();

    const primary = main.querySelectorAll('[data-variant="primary"]');
    expect(primary).toHaveLength(1);
    expect(primary[0]).toHaveTextContent('공고 찾기');
    expect(within(main).queryByRole('link', { name: '가입하기' })).toBeNull();
    expect(within(main).queryByRole('link', { name: '내 화면으로' })).toBeNull();
  });

  it('(ID 없음) Given 지역·날짜·품목 선택, When 제출, Then 고른 값만 담아 /jobs로 간다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = await renderLanding();

    await pickOption(user, '지역', '경북');
    fireEvent.change(screen.getByLabelText('작업일'), { target: { value: '2026-12-20' } });
    await pickOption(user, '품목', '과수');
    await user.click(screen.getByRole('button', { name: '공고 찾기' }));

    await waitFor(() =>
      expect(currentLocation()).toBe(
        '/jobs?regionCode=47&dateFrom=2026-12-20&dateTo=2026-12-20&cropCode=FRUIT',
      ),
    );
    await waitFor(() =>
      expect(
        requestsOf(fetchMock).some(
          (request) =>
            request.startsWith('GET /api/jobs?') &&
            request.includes('regionCode=47') &&
            request.includes('dateFrom=2026-12-20') &&
            request.includes('dateTo=2026-12-20') &&
            request.includes('cropCode=FRUIT'),
        ),
      ).toBe(true),
    );
  });

  it('(ID 없음) Given 아무것도 고르지 않음, When 제출, Then /jobs로 간다', async () => {
    const user = userEvent.setup();
    await renderLanding();

    await user.click(screen.getByRole('button', { name: '공고 찾기' }));

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
  });

  it('(ID 없음) Given 코드 조회 실패, When 렌더와 제출, Then 기본 항목만 있고 오류 없이 폼이 제출된다', async () => {
    const user = userEvent.setup();
    await renderLanding({ codesStatus: 500 });

    expect(screen.getByRole('combobox', { name: '지역' })).toHaveTextContent('전국');
    expect(screen.getByRole('combobox', { name: '품목' })).toHaveTextContent('전체');
    expect(
      screen.queryAllByRole('alert').filter((element) => element.textContent?.trim() !== ''),
    ).toEqual([]);

    fireEvent.change(screen.getByLabelText('작업일'), { target: { value: '2026-12-20' } });
    await user.click(screen.getByRole('button', { name: '공고 찾기' }));

    await waitFor(() =>
      expect(currentLocation()).toBe('/jobs?dateFrom=2026-12-20&dateTo=2026-12-20'),
    );
  });

  it('(ID 없음) Given 공고 목록, When 렌더, Then 요청 조건과 OPEN·남은 자리 필터, 4건 제한이 적용된다', async () => {
    const jobs = [
      openJob({ id: 6, title: '마감 공고', status: 'CLOSED' }),
      openJob({ id: 1, title: '공고 1' }),
      openJob({ id: 7, title: '자리 없는 공고', remainingHeadcount: 0 }),
      openJob({ id: 2, title: '공고 2' }),
      openJob({ id: 3, title: '공고 3' }),
      openJob({ id: 4, title: '공고 4' }),
      openJob({ id: 5, title: '공고 5' }),
    ];
    const { fetchMock } = await renderLanding({ jobs });

    await screen.findByRole('link', { name: '공고 1' });
    const region = screen.getByRole('region', { name: '곧 시작하는 일자리' });
    expect(jobLinksIn(region)).toEqual(['/jobs/1', '/jobs/2', '/jobs/3', '/jobs/4']);
    expect(screen.queryByRole('link', { name: '공고 5' })).toBeNull();
    expect(screen.queryByRole('link', { name: '마감 공고' })).toBeNull();
    expect(screen.queryByRole('link', { name: '자리 없는 공고' })).toBeNull();

    const jobRequests = requestsOf(fetchMock).filter((request) =>
      request.startsWith('GET /api/jobs?'),
    );
    expect(jobRequests).toHaveLength(1);
    const params = new URLSearchParams(jobRequests[0]?.slice('GET /api/jobs?'.length));
    expect(Object.fromEntries(params)).toEqual({
      dateFrom: '2026-12-17',
      sort: 'workDateAsc',
      size: '10',
    });
  });

  it('(ID 없음) Given 공고 행, When 렌더, Then 날짜·요일·지역·세부 작업·일당·남은 자리·링크가 보인다', async () => {
    await renderLanding({
      jobs: [
        openJob(),
        openJob({
          id: 102,
          title: '배 수확 일손 구합니다',
          workDetail: null,
          cropName: '과수',
          firstWorkDate: '2026-12-20',
          lastWorkDate: '2026-12-20',
          workDayCount: 1,
          dailyWage: 120000,
          remainingHeadcount: 1,
        }),
      ],
    });

    const first = await screen.findByRole('link', { name: '사과 수확 일손 구합니다' });
    expect(first).toHaveAttribute('href', '/jobs/101');
    const firstRow = within(listItemOf(first));
    expect(firstRow.getByText('12/19')).toBeVisible();
    expect(firstRow.getByText('토요일')).toBeVisible();
    expect(firstRow.getByText('경북')).toBeVisible();
    expect(firstRow.getByText('사과 수확 3일')).toBeVisible();
    expect(firstRow.getByText('130,000원')).toBeVisible();
    expect(firstRow.getByText('2자리 남음')).toBeVisible();

    const second = await screen.findByRole('link', { name: '배 수확 일손 구합니다' });
    const secondRow = within(listItemOf(second));
    expect(secondRow.getByText('12/20')).toBeVisible();
    expect(secondRow.getByText('일요일')).toBeVisible();
    expect(secondRow.getByText('과수')).toBeVisible();
    expect(secondRow.getByText('120,000원')).toBeVisible();
    expect(secondRow.getByText('1자리 남음')).toBeVisible();
  });

  it.each<[string, HandlerOptions]>([
    ['0건', { jobs: [] }],
    ['500', { jobs: [], jobsStatus: 500 }],
  ])(
    '(ID 없음) Given 공고 %s, When 렌더, Then 공고 구역을 통째로 빼고 나머지 구역은 보인다',
    async (_label, options) => {
      await renderLanding(options);

      await waitFor(
        () =>
          expect(
            screen.queryByRole('heading', { name: '곧 시작하는 일자리' }),
          ).not.toBeInTheDocument(),
        { timeout: 3000 },
      );
      expect(screen.getByRole('heading', { name: HERO_TITLE })).toBeVisible();
      expect(screen.getByRole('heading', { name: '12월은 감귤과 딸기 철' })).toBeVisible();
      expect(screen.getByRole('heading', { name: '출근한 날만큼 정산' })).toBeVisible();
      expect(screen.getByRole('heading', { name: '일손 구하기' })).toBeVisible();
    },
  );

  it('(ID 없음) Given 12월, When 농사 달력 렌더, Then 제목·강조 막대·작물 링크·숨긴 시기 글이 4.1 표대로다', async () => {
    await renderLanding();

    const heading = screen.getByRole('heading', { name: '12월은 감귤과 딸기 철' });
    expect(heading).toBeVisible();
    const region = screen.getByRole('region', { name: '12월은 감귤과 딸기 철' });
    const links = within(region).getAllByRole('link');
    expect(links.map((link) => link.textContent)).toEqual([
      '감귤',
      '딸기',
      '마늘',
      '양파',
      '고추',
      '배',
    ]);
    for (const name of ['감귤', '딸기', '마늘', '양파', '고추', '배']) {
      expect(within(region).getByRole('link', { name })).toHaveAttribute(
        'href',
        `/jobs?keyword=${encodeURIComponent(name)}`,
      );
    }
    expect(within(region).getByText('수확 12월~5월')).toBeInTheDocument();
    expect(within(region).getByText('수확 10월~12월')).toBeInTheDocument();
    expect(within(region).getByText('수확 5월~6월')).toBeInTheDocument();
    expect(within(region).getByText('심기 9월~10월')).toBeInTheDocument();

    const accentBars = Array.from(region.querySelectorAll('[data-bar][data-variant="accent"]'));
    expect(accentBars).toHaveLength(3);
    for (const bar of accentBars) {
      expect(bar.querySelector('[data-astryx-media="dark"]')).not.toBeNull();
    }
    const greenBars = region.querySelectorAll('[data-bar][data-variant="green"]');
    expect(greenBars.length).toBeGreaterThan(0);
    const bars = Array.from(region.querySelectorAll('[data-bar]'));
    expect(bars.some((bar) => bar.textContent?.trim() === '')).toBe(true);
    expect(bars.some((bar) => bar.textContent === '수확')).toBe(true);
    expect(bars.some((bar) => bar.textContent === '심기')).toBe(true);
  });

  it('(ID 없음) Given 7월, When 농사 달력 렌더, Then 고추만 이번 달 막대다', async () => {
    vi.setSystemTime(new Date('2026-07-15T03:00:00Z'));
    await renderLanding();

    const region = screen.getByRole('region', { name: '7월은 고추 철' });
    expect(region).toBeVisible();
    expect(region.querySelectorAll('[data-bar][data-variant="accent"]')).toHaveLength(1);
  });

  it('(ID 없음) Given 1월, When 농사 달력 렌더, Then 딸기 막대 두 개가 모두 이번 달 막대다', async () => {
    vi.setSystemTime(new Date('2026-01-15T03:00:00Z'));
    await renderLanding();

    const region = screen.getByRole('region', { name: '1월은 딸기 철' });
    expect(region).toBeVisible();
    expect(region.querySelectorAll('[data-bar][data-variant="accent"]')).toHaveLength(2);
  });

  it('(ID 없음) Given 근무 기록 예시 표, When 렌더, Then 표가 aria-hidden이고 고정 예시 값이다', async () => {
    await renderLanding({ jobs: [] });
    const main = screen.getByRole('main');

    expect(screen.queryByRole('table')).toBeNull();
    const table = main.querySelector('table');
    expect(table).not.toBeNull();
    const hidden = table?.closest('[aria-hidden="true"]');
    expect(hidden).not.toBeNull();
    const text = hidden?.textContent ?? '';
    for (const value of [
      '날짜',
      '출근',
      '일당',
      '12/19 (토)',
      '12/20 (일)',
      '12/21 (월)',
      '120,000원',
      '정산',
      '360,000원',
    ]) {
      expect(text).toContain(value);
    }
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then aria-hidden 안에 누를 것이 없고 사진이 없다', async () => {
    await renderLanding();
    await screen.findByRole('link', { name: '사과 수확 일손 구합니다' });
    const main = screen.getByRole('main');

    expect(main.querySelector('[aria-hidden="true"] :is(a, button)')).toBeNull();
    expect(main.querySelector('img, picture, video, canvas')).toBeNull();
  });

  it.each([
    ['넓은 화면', false, '10월'],
    ['폭 820px 이하', true, '10'],
  ])(
    '(ID 없음) Given %s, When 농사 달력 렌더, Then 달 머리글을 보이고 보조기기에 읽히지 않는다',
    async (_label, isNarrow, label) => {
      vi.stubGlobal('matchMedia', (query: string) => ({
        matches: isNarrow && query.includes('max-width'),
        media: query,
        addEventListener: () => {},
        removeEventListener: () => {},
      }));
      await renderLanding();

      const region = screen.getByRole('region', { name: '12월은 감귤과 딸기 철' });
      const month = within(region).getByText(label);
      expect(month.closest('[aria-hidden="true"]')).not.toBeNull();
    },
  );

  it('(ID 없음) Given me가 pending, When / 렌더, Then 본문이 바로 보인다', async () => {
    renderAt({
      path: '/',
      session: 'pending',
      routes: <AppRoutes />,
      handle: landingHandler({ jobs: [] }),
    });

    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent(HERO_TITLE);
    expect(screen.getByRole('search', { name: '공고 찾기' })).toBeVisible();
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then 요청은 me·csrf·codes 둘·jobs 하나뿐이다', async () => {
    const { fetchMock } = await renderLanding();

    await screen.findByRole('link', { name: '사과 수확 일손 구합니다' });
    await waitFor(() => expect(requestsOf(fetchMock).length).toBe(5));
    const requests = requestsOf(fetchMock);
    const jobsRequests = requests.filter((request) => request.startsWith('GET /api/jobs?'));
    expect(jobsRequests).toHaveLength(1);
    const params = new URLSearchParams(jobsRequests[0]?.slice('GET /api/jobs?'.length));
    expect(Object.fromEntries(params)).toEqual({
      dateFrom: '2026-12-17',
      sort: 'workDateAsc',
      size: '10',
    });
    expect(requests.filter((request) => !request.startsWith('GET /api/jobs?')).sort()).toEqual(
      [
        'GET /api/auth/csrf',
        'GET /api/codes/CROP',
        'GET /api/codes/REGION',
        'GET /api/members/me',
      ].sort(),
    );
  });

  it('(ID 없음) Given 처음 me 조회가 500, When / 렌더, Then /jobs로 이동하지 않고 랜딩을 그린다', async () => {
    renderAt({
      path: '/',
      session: 'guest',
      routes: <AppRoutes />,
      handle: (request) => {
        if (request.method === 'GET' && request.url === '/api/members/me') {
          return Promise.resolve(json(500, ERROR_BODY));
        }
        return landingHandler({ jobs: [] })(request);
      },
    });

    const heading = await screen.findByRole('heading', { level: 1 }, { timeout: 3000 });

    expect(heading).toHaveTextContent(HERO_TITLE);
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/$/);
  });
});

describe('랜딩 / 최근 공고 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given 받은 최근 공고, When 다시 받기가 503, Then 안내 없이 그대로 남는다', async () => {
    const rendered = await renderLanding();
    await screen.findByRole('link', { name: '사과 수확 일손 구합니다' });

    await failRefetch(rendered);

    expect(refetchNotices()).toHaveLength(0);
    expect(screen.getByRole('link', { name: '사과 수확 일손 구합니다' })).toBeVisible();
  });
});
