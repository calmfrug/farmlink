import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { components } from '../../api/schema';
import { AppRoutes } from '../../routes/AppRoutes';
import { codeItem } from '../../testing/codes';
import {
  currentLocation,
  hasQuery,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../../testing/session';

type JobSummary = components['schemas']['JobSummary'];
type DateCount = components['schemas']['JobDateCount'];

const JOB = {
  id: 101,
  title: '사과 저장고 선별',
  regionCode: '47',
  regionName: '경북',
  cropCode: 'FRUIT',
  cropName: '과수',
  workTypeCode: 'HARVEST',
  workTypeName: '수확',
  firstWorkDate: '2026-12-28',
  lastWorkDate: '2026-12-28',
  workDayCount: 1,
  hourlyWage: 12000,
  dailyWage: 48000,
  startTime: '09:00',
  endTime: '13:00',
  workMinutes: 240,
  restMinutes: 0,
  headcount: 5,
  remainingHeadcount: 4,
  remainingOnDate: 1,
  status: 'OPEN',
  posterId: 12,
  posterName: '김농부',
  posterGradeCode: 'GOOD',
  posterAvgRating: 4.6,
  thumbnailFileId: null,
  createdAt: '2026-12-07T09:40:00+09:00',
  editable: null,
  deletable: null,
} satisfies JobSummary;

const BY_DAY: Readonly<Record<string, JobSummary[]>> = {
  '2026-12-28': [JOB, { ...JOB, id: 102, title: '딸기 하우스 수확' }],
  '2026-12-29': [{ ...JOB, id: 103, title: '배추 마지막 수확' }],
};
const COUNTS = [
  { workDate: '2026-12-28', count: 2 },
  { workDate: '2026-12-29', count: 1 },
] satisfies DateCount[];

function dayApi({
  counts = () => json(200, COUNTS),
  jobsOf = (day) => (day === null ? [JOB] : (BY_DAY[day] ?? [])),
}: {
  counts?: () => Response;
  jobsOf?: (day: string | null) => JobSummary[];
} = {}): ApiHandler {
  return ({ method, url }) => {
    if (method !== 'GET') {
      return undefined;
    }
    if (url.startsWith('/api/codes/')) {
      return Promise.resolve(json(200, [codeItem('CROP', 'FRUIT', '과수')]));
    }
    if (hasQuery(url, '/api/jobs/date-counts')) {
      return Promise.resolve(counts());
    }
    if (hasQuery(url, '/api/jobs')) {
      const content = jobsOf(new URLSearchParams(url.split('?')[1]).get('dateFrom'));
      return Promise.resolve(
        json(200, {
          content,
          nextCursor: null,
          totalElements: content.length,
          totalCapped: false,
        }),
      );
    }
    return undefined;
  };
}

function page(content: JobSummary[]) {
  return { content, nextCursor: null, totalElements: content.length, totalCapped: false };
}

function enter(path: string, handle: ApiHandler = dayApi()) {
  return renderAt({ path, session: 'guest', routes: <AppRoutes />, handle });
}

function query(): Record<string, string> {
  return Object.fromEntries(new URLSearchParams((currentLocation() ?? '').split('?')[1] ?? ''));
}

async function rowOf(title: string): Promise<HTMLElement> {
  const row = (await screen.findByRole('link', { name: title })).closest('li');
  if (row === null) {
    throw new Error('공고가 목록 항목 안에 없습니다.');
  }
  return row;
}

describe('일자리 찾기 /jobs 날짜', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-27T09:00:00+09:00') });
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it.each([
    ['공고가 있으면', () => json(200, page([JOB])), '사과 저장고 선별'],
    ['공고가 0건이면', () => json(200, page([])), '이날은 일자리가 없어요'],
    [
      '조회가 실패하면',
      () => json(400, { code: 'INVALID_INPUT', message: '실패', fieldErrors: [] }),
      '다시 시도',
    ],
  ])(
    '[JOB-03] 공고 목록을 처음 받는 동안만 푸터를 숨길 표시가 있다: %s',
    async (_, response, shown) => {
      let respond: (response: Response) => void = () => {};
      const waiting = new Promise<Response>((resolve) => {
        respond = resolve;
      });
      const base = dayApi();
      enter('/jobs?dateFrom=2026-12-28&dateTo=2026-12-28', (request) =>
        hasQuery(request.url, '/api/jobs') ? waiting : base(request),
      );

      const list = await screen.findByRole('region', { name: '공고 목록' });
      expect(list).toHaveClass('job-list-loading');

      respond(response());

      expect(await within(list).findByText(shown)).toBeVisible();
      expect(list).not.toHaveClass('job-list-loading');
    },
  );

  it('[JOB-03] Given 거꾸로 된 기간 주소, When 로그인 확인을 기다림, Then 기준 위치 줄의 자리를 잡고 푸터를 숨길 표시가 있다가 끝나면 사라진다', async () => {
    let respond: (response: Response) => void = () => {};
    const me = new Promise<Response>((resolve) => {
      respond = resolve;
    });
    const base = dayApi();
    enter('/jobs?dateFrom=2027-01-05&dateTo=2027-01-01', (request) =>
      request.url === '/api/members/me' ? me : base(request),
    );

    const list = await screen.findByRole('region', { name: '공고 목록' });
    const conditions = screen.getByRole('complementary', { name: '찾는 조건' });
    expect(list).toHaveClass('job-list-loading');
    expect(conditions.firstElementChild).toHaveClass('base-point-wait');

    respond(json(401, { code: 'UNAUTHORIZED', message: '', fieldErrors: [] }));

    const login = await screen.findByRole('link', { name: '로그인하고 가까운 공고 찾기' });
    expect(conditions.firstElementChild).toBe(login);
    expect(list).not.toHaveClass('job-list-loading');
  });

  it('[JOB-03] Given 28일 2곳과 29일 1곳, When 날짜 없이 열고 29일을 누름, Then 28일이 먼저 보이다가 주소와 제목이 29일이 되고 그날 공고만 보인다', async () => {
    const user = userEvent.setup();
    enter('/jobs');

    expect(
      await screen.findByRole('heading', { level: 1, name: '12월 28일 월요일' }),
    ).toBeVisible();
    await rowOf('딸기 하우스 수확');
    await user.click(screen.getByRole('button', { name: '12월 29일 화요일, 일자리 1개' }));

    const row = await rowOf('배추 마지막 수확');
    expect(screen.getByRole('heading', { level: 1, name: '12월 29일 화요일' })).toBeVisible();
    expect(query()).toEqual({ dateFrom: '2026-12-29', dateTo: '2026-12-29' });
    expect(screen.queryByRole('link', { name: '딸기 하우스 수확' })).toBeNull();
    expect(within(row).getByRole('link')).toHaveAttribute('href', '/jobs/103?date=2026-12-29');
    expect(screen.queryByText(/^총 /)).toBeNull();
  });

  it('[JOB-03] Given 고른 날에 공고가 없음, When 렌더, Then 이날은 일자리가 없다는 말과 공고가 있는 다음 날짜 버튼이 보이고 누르면 그날로 간다', async () => {
    const user = userEvent.setup();
    enter('/jobs?dateFrom=2026-12-27&dateTo=2026-12-27');

    expect(await screen.findByRole('heading', { name: '이날은 일자리가 없어요' })).toBeVisible();
    await user.click(await screen.findByRole('button', { name: '12월 28일 월요일 보기' }));

    expect(await rowOf(JOB.title)).toBeVisible();
    expect(query()).toEqual({ dateFrom: '2026-12-28', dateTo: '2026-12-28' });
  });

  it('[JOB-03] Given 날짜별 수 조회가 실패, When 렌더, Then 목록은 보이고 달력은 수 없이 날짜를 고를 수 있다', async () => {
    const user = userEvent.setup();
    enter(
      '/jobs',
      dayApi({
        counts: () => json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
      }),
    );

    expect(await screen.findByRole('link', { name: JOB.title }, { timeout: 5000 })).toBeVisible();
    expect(screen.queryByText(/곳$/)).toBeNull();
    await user.click(screen.getByRole('button', { name: /^12월 29일 화요일/ }));

    expect(await rowOf('배추 마지막 수확')).toBeVisible();
    expect(query()).toEqual({ dateFrom: '2026-12-29', dateTo: '2026-12-29' });
  });

  it('[JOB-03] Given 42일 안에 공고가 없고 그 뒤에 있음, When 달력을 다음 5주로 넘김, Then 뒤의 수는 보이지만 고른 날 없이 전체 목록이 남는다', async () => {
    const user = userEvent.setup();
    const base = dayApi();
    enter('/jobs', (request) =>
      hasQuery(request.url, '/api/jobs/date-counts')
        ? Promise.resolve(
            json(
              200,
              request.url.includes('from=2026-12-27') ? [] : [{ workDate: '2027-02-16', count: 3 }],
            ),
          )
        : base(request),
    );
    await rowOf(JOB.title);

    await user.click(screen.getByRole('button', { name: '다음 5주' }));

    expect(
      await screen.findByRole('button', { name: '2월 16일 화요일, 일자리 3개' }),
    ).toBeVisible();
    expect(screen.getByRole('heading', { level: 1, name: '공고 목록' })).toBeVisible();
    expect(currentLocation()).toBe('/jobs');
  });

  it('[JOB-03] Given 지역 칩이 있고 검색어를 치다 맒, When 지역 칩을 지움, Then 치던 검색어도 비워진다', async () => {
    const user = userEvent.setup();
    enter('/jobs?regionCode=FRUIT');
    await rowOf(JOB.title);
    await user.click(screen.getByRole('button', { name: '검색 조건' }));
    await user.type(screen.getByRole('searchbox', { name: '검색어' }), '사과');

    await user.click(screen.getByRole('button', { name: /^지역: .* 조건 지우기$/ }));

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    expect(screen.getByRole('searchbox', { name: '검색어' })).toHaveValue('');
  });

  it('[JOB-03] Given 시급 공고와 끝나는 시간이 없는 일당 공고, When 렌더, Then 시급 행에 시급·하루 급여·시작과 끝·시간·그날 남은 자리가, 일당 행에 시작 시간만 보인다', async () => {
    const daily = {
      ...JOB,
      id: 104,
      title: '콩 고르기',
      hourlyWage: null,
      dailyWage: 115000,
      startTime: '07:30',
      endTime: null,
      workMinutes: null,
    } satisfies JobSummary;
    enter('/jobs', dayApi({ jobsOf: () => [JOB, daily] }));

    const hourly = within(await rowOf(JOB.title));
    expect(hourly.getByText('시급').closest('strong')).toHaveTextContent('시급 12,000원');
    expect(hourly.getByText('하루 48,000원')).toBeVisible();
    expect(hourly.getByText('09:00~13:00')).toBeVisible();
    expect(hourly.getByText('4시간')).toBeVisible();
    expect(hourly.getByText('1자리 남음')).toBeVisible();
    const row = await rowOf(daily.title);
    expect(within(row).getByText('일당').closest('strong')).toHaveTextContent('일당 115,000원');
    expect(within(row).getByText('07:30 시작')).toBeVisible();
    expect(row).not.toHaveTextContent('~');
    expect(row).not.toHaveTextContent('시간');
    expect(row).not.toHaveTextContent('하루');
  });

  it('[JOB-03] Given 검색어와 최소 하루 급여가 적용됨, When 검색어 칩을 지움, Then 주소와 날짜별 수 요청에서 검색어만 빠진다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      '/jobs?keyword=사과&minWage=40000&dateFrom=2026-12-28&dateTo=2026-12-28',
    );
    await rowOf(JOB.title);
    expect(
      screen.getByRole('button', { name: '최소 하루 급여: 40,000원 조건 지우기' }),
    ).toBeVisible();

    await user.click(screen.getByRole('button', { name: '검색어: 사과 조건 지우기' }));

    await waitFor(() =>
      expect(query()).toEqual({
        minWage: '40000',
        dateFrom: '2026-12-28',
        dateTo: '2026-12-28',
      }),
    );
    await waitFor(() =>
      expect(
        requestsOf(fetchMock)
          .filter((request) => request.includes('/date-counts?'))
          .at(-1),
      ).toBe('GET /api/jobs/date-counts?minWage=40000&from=2026-12-27&to=2027-02-06'),
    );
    expect(screen.queryByRole('button', { name: /^검색어: 사과/ })).toBeNull();
  });

  it('[JOB-03] Given 급여 필터, When 시급을 고름, Then wageType이 주소와 요청에 실리고 고른 날은 남는다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/jobs?dateFrom=2026-12-28&dateTo=2026-12-28');
    await rowOf(JOB.title);

    await user.click(screen.getByRole('combobox', { name: '급여' }));
    await user.click(screen.getByRole('option', { name: '시급' }));

    await waitFor(() =>
      expect(query()).toEqual({
        wageType: 'HOURLY',
        dateFrom: '2026-12-28',
        dateTo: '2026-12-28',
      }),
    );
    await waitFor(() =>
      expect(
        requestsOf(fetchMock)
          .filter((request) => request.startsWith('GET /api/jobs?'))
          .at(-1),
      ).toContain('wageType=HOURLY'),
    );
    expect(screen.getByRole('combobox', { name: '급여' })).toHaveTextContent('시급');
  });
});
