import { screen, waitFor, within } from '@testing-library/react';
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

const HERO_TITLE = '우리 동네 농가 일자리';

const REGION_CODES = [
  codeItem('REGION', '47', '경북'),
  codeItem('REGION', '44', '충남'),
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

function dayCounts(counted: Readonly<Record<string, number>>) {
  return json(
    200,
    Object.entries(counted).map(([workDate, count]) => ({ workDate, count })),
  );
}

type HandlerOptions = {
  jobs?: components['schemas']['JobSummary'][];
  jobsStatus?: number;
  codesStatus?: number;
  counts?: (url: URL) => Promise<Response>;
};

function landingHandler({
  jobs = [openJob()],
  jobsStatus = 200,
  codesStatus = 200,
  counts = () => Promise.resolve(json(200, [])),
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
    if (url === '/api/codes/WORK_TYPE') {
      return Promise.resolve(json(200, WORK_TYPE_CODES));
    }
    if (hasQuery(url, '/api/jobs/date-counts')) {
      return counts(new URL(url, 'http://localhost'));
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
        '일자리',
        '로그인',
        '가입',
      ]),
    );
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then 4.1 문구와 h2 순서대로다', async () => {
    await renderLanding();
    await screen.findByRole('link', { name: '사과 수확 일손 구합니다' });

    expect(screen.getByText('몇 시간만 하는 일도, 며칠 이어지는 일도 있어요.')).toBeVisible();
    expect(screen.getByRole('search', { name: '공고 찾기' })).toBeVisible();
    const titles = screen
      .getAllByRole('heading', { level: 2 })
      .map((title) => title.textContent?.replace(/\s+/g, ' ').trim());
    expect(titles).toEqual(['곧 시작하는 일', '12월은 감귤과 딸기 철', '일손 구하기']);
    const jobs = within(screen.getByRole('region', { name: '곧 시작하는 일' }));
    expect(jobs.getByRole('link', { name: '전체 보기' })).toHaveAttribute('href', '/jobs');
    const calendar = within(screen.getByRole('region', { name: '12월은 감귤과 딸기 철' }));
    expect(calendar.getByText('작물을 누르면 공고가 나와요.')).toBeVisible();
    expect(calendar.getByText('지역과 품종마다 시기가 달라요. (농촌진흥청 자료)')).toBeVisible();
    const hire = within(screen.getByRole('region', { name: '일손 구하기' }));
    expect(hire.getByText(/^날짜와 시간, 시급이나 일당을 적어 공고를 올려요\./)).toBeVisible();
    expect(hire.getByRole('link', { name: '공고 등록하기' })).toHaveAttribute('href', '/jobs/new');
    expect(screen.getByText('포트폴리오로 만든 데모예요.')).toBeVisible();
    const main = within(screen.getByRole('main'));
    expect(main.queryByRole('link', { name: '가입하기' })).toBeNull();
    expect(main.queryByRole('link', { name: '내 화면으로' })).toBeNull();
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then h1이 하나이고 사진 저작자와 라이선스 링크가 있다', async () => {
    await renderLanding();

    const titles = screen.getAllByRole('heading', { level: 1 });
    expect(titles).toHaveLength(1);
    expect(titles[0]).toHaveTextContent(/^우리 동네 농가 일자리$/);
    const photo = within(screen.getByRole('figure'));
    expect(photo.getByRole('img', { name: '산 아래 펼쳐진 가을 논' })).toBeVisible();
    expect(photo.getByText(/^전북 완주의 가을 논/)).toBeVisible();
    expect(photo.getByRole('link', { name: 'Shamus7792003' })).toHaveAttribute(
      'href',
      'https://commons.wikimedia.org/wiki/File:Wanju_county_(autumn_rice_field_ready_for_harvesting_near_Gui_Lake)..JPG',
    );
    expect(photo.getByRole('link', { name: 'CC BY-SA 4.0' })).toHaveAttribute(
      'href',
      'https://creativecommons.org/licenses/by-sa/4.0/deed.ko',
    );
  });

  it('[JOB-03] Given 경북과 28일을 고름, When 폼 제출, Then /jobs가 그 지역과 날짜로 열린다', async () => {
    vi.setSystemTime(new Date('2026-12-26T03:00:00Z'));
    const user = userEvent.setup();
    const { fetchMock } = await renderLanding();

    await pickOption(user, '지역', '경북');
    await user.click(screen.getByRole('button', { name: /^12월 28일 월요일/ }));
    await user.click(screen.getByRole('button', { name: '28일 일자리 보기' }));

    await waitFor(() =>
      expect(currentLocation()).toBe('/jobs?regionCode=47&dateFrom=2026-12-28&dateTo=2026-12-28'),
    );
    await waitFor(() =>
      expect(
        requestsOf(fetchMock).some(
          (request) =>
            request.startsWith('GET /api/jobs?') &&
            request.includes('regionCode=47') &&
            request.includes('dateFrom=2026-12-28') &&
            request.includes('dateTo=2026-12-28'),
        ),
      ).toBe(true),
    );
  });

  it('[JOB-03] Given 28일 5곳, When 28일을 고름, Then 버튼이 "28일 일자리 5곳 보기"다', async () => {
    vi.setSystemTime(new Date('2026-12-26T03:00:00Z'));
    const user = userEvent.setup();
    await renderLanding({
      counts: () => Promise.resolve(dayCounts({ '2026-12-27': 2, '2026-12-28': 5 })),
    });

    expect(await screen.findByRole('button', { name: '27일 일자리 2곳 보기' })).toBeVisible();
    const day = screen.getByRole('button', { name: '12월 28일 월요일, 일자리 5개' });
    expect(day).toHaveAttribute('aria-pressed', 'false');
    await user.click(day);

    expect(day).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: '28일 일자리 5곳 보기' })).toBeVisible();
    await user.click(screen.getByRole('button', { name: '12월 29일 화요일, 일자리 0개' }));
    expect(screen.getByRole('button', { name: '29일 일자리 보기' })).toBeVisible();
  });

  it('[JOB-03] Given 날짜별 수 조회 실패, When 28일을 고름, Then 버튼이 "28일 일자리 보기"다', async () => {
    vi.setSystemTime(new Date('2026-12-26T03:00:00Z'));
    const user = userEvent.setup();
    const counts = vi.fn(() => Promise.resolve(json(400, ERROR_BODY)));
    await renderLanding({ counts });
    await waitFor(() => expect(counts).toHaveBeenCalled());

    expect(screen.getByRole('button', { name: '일자리 보기' })).toBeVisible();
    await user.click(screen.getByRole('button', { name: '12월 28일 월요일' }));

    expect(screen.getByRole('button', { name: '28일 일자리 보기' })).toBeVisible();
  });

  it('[JOB-03] Given 전국의 수, When 지역을 바꿔 새 수를 기다림, Then 앞 지역의 수를 보이지 않는다', async () => {
    vi.setSystemTime(new Date('2026-12-26T03:00:00Z'));
    const user = userEvent.setup();
    let answer: (response: Response) => void = () => {};
    await renderLanding({
      counts: (url) =>
        url.searchParams.get('regionCode') === '47'
          ? new Promise((resolve) => {
              answer = resolve;
            })
          : Promise.resolve(dayCounts({ '2026-12-28': 5 })),
    });
    await screen.findByRole('button', { name: '28일 일자리 5곳 보기' });

    await pickOption(user, '지역', '경북');
    expect(await screen.findByRole('button', { name: '28일 일자리 보기' })).toBeVisible();

    answer(dayCounts({ '2026-12-28': 3 }));
    expect(await screen.findByRole('button', { name: '28일 일자리 3곳 보기' })).toBeVisible();
  });

  it('(ID 없음) Given 7일 안에 공고가 없고 아무것도 고르지 않음, When 제출, Then /jobs로 간다', async () => {
    const user = userEvent.setup();
    await renderLanding();

    await user.click(screen.getByRole('button', { name: '일자리 보기' }));

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
  });

  it('(ID 없음) Given 코드 조회 실패, When 렌더와 제출, Then 기본 항목만 있고 오류 없이 폼이 제출된다', async () => {
    const user = userEvent.setup();
    await renderLanding({ codesStatus: 500 });

    expect(screen.getByRole('combobox', { name: '지역' })).toHaveTextContent('전국');
    expect(
      screen.queryAllByRole('alert').filter((element) => element.textContent?.trim() !== ''),
    ).toEqual([]);

    await user.click(screen.getByRole('button', { name: /^12월 20일/ }));
    await user.click(screen.getByRole('button', { name: '20일 일자리 보기' }));

    await waitFor(() =>
      expect(currentLocation()).toBe('/jobs?dateFrom=2026-12-20&dateTo=2026-12-20'),
    );
  });

  it('(ID 없음) Given 공고 목록, When 렌더, Then 요청 조건과 OPEN·남은 자리 필터, 6건 제한이 적용된다', async () => {
    const jobs = [
      openJob({ id: 6, title: '마감 공고', status: 'CLOSED' }),
      openJob({ id: 1, title: '공고 1' }),
      openJob({ id: 7, title: '자리 없는 공고', remainingHeadcount: 0 }),
      openJob({ id: 2, title: '공고 2' }),
      openJob({ id: 3, title: '공고 3' }),
      openJob({ id: 4, title: '공고 4' }),
      openJob({ id: 5, title: '공고 5' }),
      openJob({ id: 8, title: '공고 8' }),
      openJob({ id: 9, title: '공고 9' }),
    ];
    const { fetchMock } = await renderLanding({ jobs });

    await screen.findByRole('link', { name: '공고 1' });
    const region = screen.getByRole('region', { name: '곧 시작하는 일' });
    expect(jobLinksIn(region)).toEqual([
      '/jobs/1',
      '/jobs/2',
      '/jobs/3',
      '/jobs/4',
      '/jobs/5',
      '/jobs/8',
    ]);
    expect(screen.queryByRole('link', { name: '공고 9' })).toBeNull();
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

  it('(ID 없음) Given 공고 행, When 렌더, Then 날짜·시간·지역·급여·남은 자리·링크가 보인다', async () => {
    await renderLanding({
      jobs: [
        openJob({ endTime: '17:00', workMinutes: 480 }),
        openJob({
          id: 102,
          title: '배 수확 일손 구합니다',
          firstWorkDate: '2026-12-20',
          lastWorkDate: '2026-12-20',
          workDayCount: 1,
          dailyWage: 48000,
          hourlyWage: 12000,
          remainingHeadcount: 1,
        }),
      ],
    });

    const first = await screen.findByRole('link', { name: '사과 수확 일손 구합니다' });
    expect(first).toHaveAttribute('href', '/jobs/101');
    expect(first.closest('h3')).not.toBeNull();
    const firstRow = within(listItemOf(first));
    expect(firstRow.getByText('12/19 토')).toBeVisible();
    expect(firstRow.getByText('08:00~17:00')).toBeVisible();
    expect(firstRow.getByText('8시간')).toBeVisible();
    expect(firstRow.getByText('작업일 3일')).toBeVisible();
    expect(firstRow.getByText('경북')).toBeVisible();
    expect(firstRow.getByText('130,000원')).toHaveTextContent('일당 130,000원');
    expect(firstRow.getByText('2자리 남음')).toBeVisible();

    const secondRow = within(
      listItemOf(await screen.findByRole('link', { name: '배 수확 일손 구합니다' })),
    );
    expect(secondRow.getByText('12/20 일')).toBeVisible();
    expect(secondRow.getByText('08:00 시작')).toBeVisible();
    expect(secondRow.queryByText(/^작업일/)).toBeNull();
    expect(secondRow.getByText('12,000원')).toHaveTextContent('시급 12,000원');
    expect(secondRow.getByText('하루 48,000원')).toBeVisible();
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
          expect(screen.queryByRole('heading', { name: '곧 시작하는 일' })).not.toBeInTheDocument(),
        { timeout: 3000 },
      );
      expect(screen.getByRole('heading', { name: HERO_TITLE })).toBeVisible();
      expect(screen.getByRole('heading', { name: '12월은 감귤과 딸기 철' })).toBeVisible();
      expect(screen.getByRole('search', { name: '공고 찾기' })).toBeVisible();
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

    expect(region.querySelectorAll('.crop-bar-now')).toHaveLength(3);
    expect(region.querySelectorAll('.crop-bar-plant')).toHaveLength(3);
    const bars = Array.from(region.querySelectorAll('.crop-bar'), (bar) => bar.textContent);
    expect(bars.filter((text) => text === '')).toHaveLength(1);
    expect(bars.filter((text) => text === '심기')).toHaveLength(3);
    for (const bar of region.querySelectorAll('.crop-bar')) {
      expect(bar.closest('[aria-hidden="true"]')).not.toBeNull();
    }
  });

  it('(ID 없음) Given 7월, When 농사 달력 렌더, Then 고추만 이번 달 막대다', async () => {
    vi.setSystemTime(new Date('2026-07-15T03:00:00Z'));
    await renderLanding();

    const region = screen.getByRole('region', { name: '7월은 고추 철' });
    expect(region).toBeVisible();
    expect(region.querySelectorAll('.crop-bar-now')).toHaveLength(1);
  });

  it('(ID 없음) Given 1월, When 농사 달력 렌더, Then 딸기 막대 두 개가 모두 이번 달 막대다', async () => {
    vi.setSystemTime(new Date('2026-01-15T03:00:00Z'));
    await renderLanding();

    const region = screen.getByRole('region', { name: '1월은 딸기 철' });
    expect(region).toBeVisible();
    expect(region.querySelectorAll('.crop-bar-now')).toHaveLength(2);
  });

  it('(ID 없음) Given 지원자 예시, When 두 명을 수락, Then 자리가 차고 남은 버튼을 누를 수 없다', async () => {
    const user = userEvent.setup();
    await renderLanding({ jobs: [] });
    const example = within(screen.getByRole('region', { name: '지원자 고르기 예시' }));

    expect(example.getByRole('img', { name: '4명 중 2명' })).toBeVisible();
    expect(example.getByText('눌러 볼 수 있는 예시예요.')).toBeVisible();
    await user.click(example.getByRole('button', { name: '이일손 수락' }));
    expect(example.getByRole('button', { name: '이일손 수락함' })).toHaveFocus();
    await user.click(example.getByRole('button', { name: '오미영 수락' }));

    expect(example.getByRole('img', { name: '4명 중 4명' })).toBeVisible();
    expect(example.getByText('네 명이 다 찼어요.')).toBeVisible();
    expect(example.getByRole('button', { name: '장태식 수락' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it('(ID 없음) Given 랜딩, When 렌더, Then aria-hidden 안에 누를 것이 없고 사진은 한 장이다', async () => {
    await renderLanding();
    await screen.findByRole('link', { name: '사과 수확 일손 구합니다' });
    const main = screen.getByRole('main');

    expect(main.querySelector('[aria-hidden="true"] :is(a, button)')).toBeNull();
    expect(main.querySelectorAll('img, picture > img, video, canvas')).toHaveLength(1);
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

  it('(ID 없음) Given 랜딩, When 렌더, Then 요청은 me·csrf·지역 코드·날짜별 수·jobs 하나뿐이다', async () => {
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
        'GET /api/codes/REGION',
        'GET /api/jobs/date-counts?from=2026-12-17&to=2026-12-23',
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
