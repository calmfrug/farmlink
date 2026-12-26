import { pickOption, queryAlert } from './testHelpers';
import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { stubScreen } from '../../testing/media';
import { toggleOption } from '../../testing/multiSelect';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  hasQuery,
  currentLocation,
  flushQueryNotifications,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
  type Session,
} from '../../testing/session';
import { withFailingCodes } from '../../testing/codes';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import { codeItem } from '../../testing/codes';

const CODES: Record<string, components['schemas']['CodeItem'][]> = {
  REGION: [codeItem('REGION', '46', '전남'), codeItem('REGION', '47', '경북')],
  CROP: [codeItem('CROP', 'FRUIT', '과수'), codeItem('CROP', 'VEGETABLE', '채소')],
  WORK_TYPE: [codeItem('WORK_TYPE', 'HARVEST', '수확')],
};

const JOB = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  regionCode: '47',
  regionName: '경북',
  cropCode: 'FRUIT',
  cropName: '과수',
  workTypeCode: 'HARVEST',
  workTypeName: '수확',
  firstWorkDate: '2026-12-10',
  lastWorkDate: '2026-12-14',
  workDayCount: 3,
  dailyWage: 120000,
  startTime: '08:00',
  restMinutes: 0,
  headcount: 5,
  remainingHeadcount: 2,
  status: 'OPEN',
  posterId: 12,
  posterName: '김농부',
  posterGradeCode: 'GOOD',
  posterAvgRating: 4.6,
  thumbnailFileId: 55,
  createdAt: '2026-12-07T09:40:00+09:00',
  editable: null,
  deletable: null,
} satisfies components['schemas']['JobSummary'];

const RANGE_MESSAGE = '시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.';

function page<T>(content: readonly T[]) {
  return {
    content: [...content],
    nextCursor: null,
    totalElements: content.length,
    totalCapped: false,
  };
}

function pagedApi(pages: Record<string, () => Response>): ApiHandler {
  const other = searchApi();
  return (request) => {
    if (request.method === 'GET' && hasQuery(request.url, '/api/jobs')) {
      const cursor = new URLSearchParams(request.url.split('?')[1]).get('cursor') ?? '';
      return Promise.resolve(
        pages[cursor]?.() ?? json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
      );
    }
    return other(request);
  };
}

const NEXT_JOB = {
  ...JOB,
  id: 102,
  title: '둘째 쪽 공고',
} satisfies components['schemas']['JobSummary'];
const FIRST_PAGE = {
  content: [JOB],
  nextCursor: 'c1',
  totalElements: 41,
  totalCapped: false,
} satisfies components['schemas']['CountedCursorPageJobSummary'];
const LAST_PAGE = {
  content: [NEXT_JOB],
  nextCursor: null,
  totalElements: null,
  totalCapped: null,
} satisfies components['schemas']['CountedCursorPageJobSummary'];

function searchApi(search: () => Response = () => json(200, page([JOB]))): ApiHandler {
  return ({ method, url }) => {
    const code = /^\/api\/codes\/(\w+)$/.exec(url)?.[1];
    if (method === 'GET' && code !== undefined && code in CODES) {
      return Promise.resolve(json(200, CODES[code]));
    }
    if (method === 'GET' && hasQuery(url, '/api/jobs/date-counts')) {
      return Promise.resolve(json(200, []));
    }
    if (method === 'GET' && hasQuery(url, '/api/jobs')) {
      return Promise.resolve(search());
    }
    return undefined;
  };
}

function codesPending(): ApiHandler {
  const other = searchApi();
  return (request) =>
    request.url.startsWith('/api/codes/') ? new Promise<Response>(() => {}) : other(request);
}

function enter(path: string, handle: ApiHandler = searchApi(), session: Session = 'guest') {
  return renderAt({ path, session, routes: <AppRoutes />, handle });
}

function searchRequests(fetchMock: Parameters<typeof requestsOf>[0]): URLSearchParams[] {
  return requestsOf(fetchMock)
    .filter((request) => request.startsWith('GET /api/jobs?'))
    .map((request) => new URLSearchParams(request.slice('GET /api/jobs?'.length)));
}

async function card(title: string): Promise<HTMLElement> {
  const link = await screen.findByRole('link', { name: title });
  const item = link.closest('li');
  if (item === null) {
    throw new Error('카드가 목록 항목 안에 없습니다.');
  }
  return item;
}

function searchParams(): URLSearchParams {
  const location = currentLocation() ?? '';
  return new URLSearchParams(location.slice(location.indexOf('?') + 1));
}

async function openConditions(user: ReturnType<typeof userEvent.setup>): Promise<void> {
  await user.click(screen.getByRole('button', { name: /^검색 조건/ }));
}

describe('일자리 찾기 /jobs', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-03] Given 코드 응답이 오지 않음, When 코드 조건 없이 진입, Then 목록이 먼저 보이고 조건 오류 안내가 없다', async () => {
    enter('/jobs', codesPending());

    expect(await card(JOB.title)).toBeVisible();
    expect(
      screen.queryByText(/목록을 불러오지 못해 지금은 고를 수 없어요/),
    ).not.toBeInTheDocument();
  });

  it('[JOB-03] Given 코드 응답이 오지 않음, When 코드 조건이 있는 주소로 진입, Then 코드를 받을 때까지 목록을 요청하지 않는다', async () => {
    const { fetchMock } = enter('/jobs?regionCode=47', codesPending());

    await waitFor(() => expect(requestsOf(fetchMock)).toContain('GET /api/codes/REGION'));
    await flushQueryNotifications();

    expect(searchRequests(fetchMock)).toEqual([]);
  });

  it('[JOB-03] Given 공고 목록 응답, When 렌더, Then 카드에 4.4 카드 필드가 보인다', async () => {
    enter('/jobs');

    const item = within(await card(JOB.title));

    expect(item.getByText('경북')).toBeVisible();
    expect(item.getByText('12월 10일 외 2일')).toBeVisible();
    expect(item.getByText('08:00 시작')).toBeVisible();
    expect(item.getByText('일당').closest('strong')).toHaveTextContent('일당 120,000원');
    expect(item.getByText('2자리 남음')).toBeVisible();
    expect(item.getByText('김농부')).toBeVisible();
    expect(item.getByText('4.6')).toBeVisible();
  });

  it.each([
    [3, '12월 10일 외 2일'],
    [1, '12월 10일'],
  ])(
    '[JOB-03] Given workDayCount %i인 공고, When 렌더, Then 작업일이 "%s"다',
    async (workDayCount, expected) => {
      enter(
        '/jobs',
        searchApi(() => json(200, page([{ ...JOB, workDayCount }]))),
      );

      const item = within(await card(JOB.title));

      expect(item.getByText(expected)).toBeVisible();
      expect(item.queryByText(/외 \d+일/)).toBe(
        workDayCount === 1 ? null : item.getByText(expected),
      );
    },
  );

  it('[JOB-03] Given posterAvgRating null, When 렌더, Then 평점이 없고 구인자 이름은 있다', async () => {
    enter(
      '/jobs',
      searchApi(() => json(200, page([{ ...JOB, posterAvgRating: null }]))),
    );

    const item = within(await card(JOB.title));

    expect(item.queryByText(/평점/)).not.toBeInTheDocument();
    expect(item.getByText('김농부')).toBeVisible();
  });

  it('[JOB-03] Given 사진이 있는 공고, When 렌더, Then 행에 사진이 없다', async () => {
    enter('/jobs');

    expect((await card(JOB.title)).querySelector('img')).toBeNull();
  });

  it('[JOB-03] Given 공고 한 건, When 렌더, Then 행의 글이 제목, 지역, 구인자, 평점, 작업일, 시간, 급여, 남은 자리 순서다', async () => {
    enter('/jobs');

    const text = (await card(JOB.title)).textContent ?? '';
    const order = [
      JOB.title,
      '경북',
      '김농부',
      '4.6',
      '12월 10일 외 2일',
      '08:00 시작',
      '일당 120,000원',
      '2자리 남음',
    ];
    let from = 0;
    const found = order.map((part) => {
      const index = text.indexOf(part, from);
      from = index < 0 ? from : index + part.length;
      return index;
    });

    expect(found.every((index) => index >= 0)).toBe(true);
  });

  it('[JOB-03] Given 공고 검색 화면, When 렌더, Then 드롭다운 이름이 "품목"이고 열면 분류 이름이 보이며 "작물" 드롭다운은 없다', async () => {
    const user = userEvent.setup();
    enter('/jobs');
    await card(JOB.title);

    const combobox = await screen.findByRole('combobox', { name: /^품목/ });
    await user.click(combobox);

    expect(await screen.findByRole('option', { name: '과수' })).toBeVisible();
    expect(screen.getByRole('option', { name: '채소' })).toBeVisible();
    expect(screen.queryByRole('combobox', { name: /^작물/ })).not.toBeInTheDocument();
  });

  it('[JOB-03] Given 공고 한 건, When 렌더, Then 그 행에서 링크는 제목 하나이고 /jobs/{id}를 가리킨다', async () => {
    enter('/jobs');

    const links = within(await card(JOB.title)).getAllByRole('link');

    expect(links).toHaveLength(1);
    expect(links[0]).toHaveAttribute('href', `/jobs/${JOB.id}`);
  });

  it('[JOB-03] Given URL regionCode=47&sort=wageDesc&page=2, When 렌더, Then GET /api/jobs에 같은 키를 보내고 page, size, cursor는 보내지 않는다', async () => {
    const { fetchMock } = enter('/jobs?regionCode=47&sort=wageDesc&page=2');

    await card(JOB.title);

    expect(searchRequests(fetchMock).map((params) => Object.fromEntries(params))).toEqual([
      { regionCode: '47', sort: 'wageDesc' },
    ]);
  });

  it('[JOB-03] Given 필터 값을 바꾸고, When [검색], Then 값이 URL에 쓰이고 page가 1이 된다', async () => {
    const user = userEvent.setup();
    enter('/jobs?sort=wageDesc&page=3');
    await card(JOB.title);

    await toggleOption(user, '품목', '과수');
    await toggleOption(user, '지역', '경북');
    await openConditions(user);
    fireEvent.change(screen.getByLabelText('작업일 시작'), { target: { value: '2026-12-10' } });
    await user.type(screen.getByLabelText('최소 하루 급여'), '100000');
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() =>
      expect(Object.fromEntries(searchParams())).toEqual({
        sort: 'wageDesc',
        regionCode: '47',
        cropCode: 'FRUIT',
        dateFrom: '2026-12-10',
        minWage: '100000',
      }),
    );
  });

  it('[JOB-03] Given 최소 하루 급여에 쉼표를 넣음, When [검색], Then 쉼표를 지운 값이 URL에 쓰인다', async () => {
    const user = userEvent.setup();
    enter('/jobs');
    await card(JOB.title);

    await openConditions(user);
    await user.type(screen.getByLabelText('최소 하루 급여'), '100,000');
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() => expect(searchParams().get('minWage')).toBe('100000'));
  });

  it.each(['/jobs?keyword=샤인', '/jobs?cropCode=FRUIT', '/jobs?sort=wageDesc'])(
    '[JOB-03] Given 조건 버튼 없이 %s, When [초기화], Then 쿼리가 모두 지워진다',
    async (path) => {
      const user = userEvent.setup();
      enter(path);
      await card(JOB.title);

      await user.click(screen.getByRole('button', { name: '초기화' }));

      await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    },
  );

  it('[JOB-03] Given 쿼리가 있는 URL, When [초기화], Then 쿼리가 모두 지워진다', async () => {
    const user = userEvent.setup();
    enter('/jobs?regionCode=47&minWage=100000&sort=wageDesc&page=2');
    await card(JOB.title);

    await user.click(screen.getByRole('button', { name: '초기화' }));

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    expect(screen.getByLabelText('최소 하루 급여')).toHaveValue('');
  });

  it('[JOB-03] Given 정렬 선택, When 열기, Then 라벨이 최신순, 하루 급여 높은순, 작업일 빠른순이고 기본은 최신순이다', async () => {
    const user = userEvent.setup();
    enter('/jobs');
    await card(JOB.title);

    const sort = screen.getByRole('combobox', { name: '정렬' });
    await user.click(sort);
    const labels = within(screen.getByRole('listbox', { name: '정렬' }))
      .getAllByRole('option')
      .map((option) => option.textContent);

    expect(labels).toEqual(['최신순', '하루 급여 높은순', '작업일 빠른순']);
    expect(sort).toHaveTextContent('최신순');
  });

  it('[JOB-03] Given 정렬을 하루 급여 높은순으로 바꿈, When 선택, Then URL sort가 wageDesc이고 page가 1이 된다', async () => {
    const user = userEvent.setup();
    enter('/jobs?page=3');
    await card(JOB.title);

    await pickOption(user, '정렬', '하루 급여 높은순');

    await waitFor(() => expect(Object.fromEntries(searchParams())).toEqual({ sort: 'wageDesc' }));
  });

  it('[JOB-03] Given URL sort=price, When 렌더, Then sort를 보내지 않고 오류를 보이지 않는다', async () => {
    const { fetchMock } = enter('/jobs?sort=price');

    await card(JOB.title);

    expect(searchRequests(fetchMock).map((params) => params.has('sort'))).toEqual([false]);
    expect(queryAlert()).not.toBeInTheDocument();
    expect(screen.queryByText(/다시 시도/)).not.toBeInTheDocument();
  });

  it('[JOB-03] Given dateFrom > dateTo, When [검색], Then 요청하지 않고 작업일 입력 아래 5절 기간 문구가 보인다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/jobs');
    await card(JOB.title);
    await openConditions(user);

    fireEvent.change(screen.getByLabelText('작업일 시작'), { target: { value: '2026-12-20' } });
    fireEvent.change(screen.getByLabelText('작업일 종료'), { target: { value: '2026-12-10' } });
    await user.click(screen.getByRole('button', { name: '검색' }));

    expect(await screen.findByText(RANGE_MESSAGE)).toBeVisible();
    expect(screen.getByLabelText('작업일 종료')).toHaveAccessibleDescription(RANGE_MESSAGE);
    expect(currentLocation()).toBe('/jobs');
    expect(searchRequests(fetchMock)).toHaveLength(1);
  });

  it('[JOB-03] Given URL의 dateFrom > dateTo, When 렌더, Then 요청하지 않고 작업일 입력 아래 5절 기간 문구가 보인다', async () => {
    const { fetchMock } = enter('/jobs?dateFrom=2026-12-20&dateTo=2026-12-10');

    expect(await screen.findByText(RANGE_MESSAGE)).toBeVisible();
    expect(searchRequests(fetchMock)).toHaveLength(0);
  });

  it.each(['-1', '1.5'])(
    '[JOB-03] Given minWage에 %s, When blur, Then "0 이상의 숫자만 입력하세요."다',
    async (value) => {
      const user = userEvent.setup();
      enter('/jobs');
      await card(JOB.title);

      await openConditions(user);
      await user.type(screen.getByLabelText('최소 하루 급여'), value);
      await user.tab();

      expect(screen.getByLabelText('최소 하루 급여')).toHaveAccessibleDescription(
        '0 이상의 숫자만 입력하세요.',
      );
    },
  );

  it('[JOB-03] Given 결과 0건, When 렌더, Then 빈 상태 문구와 [초기화] 링크가 보인다', async () => {
    enter(
      '/jobs?regionCode=46',
      searchApi(() => json(200, page([]))),
    );

    const list = await screen.findByRole('region', { name: '공고 목록' });

    expect(await within(list).findByText('조건에 맞는 공고가 없어요.')).toBeVisible();
    expect(within(list).getByRole('link', { name: '초기화' })).toHaveAttribute('href', '/jobs');
  });

  it('[JOB-03] Given 조회가 500, When 렌더, Then 목록 영역 안에 오류 문구와 [다시 시도]가 보인다', async () => {
    enter(
      '/jobs',
      searchApi(() => json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] })),
    );

    const list = await screen.findByRole('region', { name: '공고 목록' });

    expect(
      await within(list).findByText(
        '잠시 문제가 생겼어요. 다시 시도해 주세요.',
        {},
        { timeout: 3000 },
      ),
    ).toBeVisible();
    expect(within(list).getByRole('button', { name: '다시 시도' })).toBeVisible();
  });

  it('[JOB-03] Given 카드, When 클릭, Then /jobs/:id로 이동한다', async () => {
    const user = userEvent.setup();
    enter('/jobs');

    await user.click(await screen.findByRole('link', { name: JOB.title }));

    await waitFor(() => expect(currentLocation()).toBe('/jobs/101'));
  });

  it('[JOB-03] Given 필터 입력 뒤 [검색] 전, When 정렬을 바꾸고 [더 보기], Then 입력한 필터 값이 남는다', async () => {
    const user = userEvent.setup();
    enter('/jobs', pagedApi({ '': () => json(200, FIRST_PAGE), c1: () => json(200, LAST_PAGE) }));
    await card(JOB.title);

    await openConditions(user);
    await user.type(screen.getByLabelText('최소 하루 급여'), '100000');
    await pickOption(user, '정렬', '하루 급여 높은순');
    await waitFor(() => expect(searchParams().get('sort')).toBe('wageDesc'));
    await user.click(await screen.findByRole('button', { name: '더 보기' }));
    await card(NEXT_JOB.title);

    expect(screen.getByLabelText('최소 하루 급여')).toHaveValue('100000');
  });

  it('[JOB-03] Given 쿼리에 필터가 없고 입력한 필터가 있음, When [초기화], Then 입력도 지워진다', async () => {
    const user = userEvent.setup();
    enter('/jobs?sort=wageDesc');
    await card(JOB.title);

    await openConditions(user);
    await user.type(screen.getByLabelText('최소 하루 급여'), '100000');
    await user.click(screen.getByRole('button', { name: '초기화' }));

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    expect(screen.getByLabelText('최소 하루 급여')).toHaveValue('');
  });

  it.each(['/jobs?sort=wageDesc', '/jobs'])(
    '[JOB-03] Given %s에서 결과 0건이고 입력한 필터가 있음, When 빈 상태의 [초기화] 링크, Then 쿼리가 없고 입력도 지워진다',
    async (path) => {
      const user = userEvent.setup();
      enter(
        path,
        searchApi(() => json(200, page([]))),
      );
      const list = within(await screen.findByRole('region', { name: '공고 목록' }));
      const link = await list.findByRole('link', { name: '초기화' });

      await openConditions(user);
      await user.type(screen.getByLabelText('최소 하루 급여'), '100000');
      await user.click(link);

      await waitFor(() => expect(currentLocation()).toBe('/jobs'));
      expect(screen.getByLabelText('최소 하루 급여')).toHaveValue('');
    },
  );

  it.each([
    ['Ctrl', { ctrlKey: true }],
    ['Cmd', { metaKey: true }],
    ['Shift', { shiftKey: true }],
    ['가운데 버튼', { button: 1 }],
  ])(
    '[JOB-03] Given 결과 0건이고 입력한 필터가 있음, When 빈 상태의 [초기화] 링크를 %s 클릭으로 새 탭에 염, Then 현재 탭 입력은 남는다',
    async (_name, init) => {
      const user = userEvent.setup();
      enter(
        '/jobs',
        searchApi(() => json(200, page([]))),
      );
      const list = within(await screen.findByRole('region', { name: '공고 목록' }));
      const link = await list.findByRole('link', { name: '초기화' });

      await openConditions(user);
      await user.type(screen.getByLabelText('최소 하루 급여'), '100000');
      fireEvent.click(link, init);

      expect(screen.getByLabelText('최소 하루 급여')).toHaveValue('100000');
    },
  );

  it('[JOB-03] Given [검색]으로 기간 문구가 보임, When 종료일을 시작일 뒤로 고침, Then 다음 제출 전에 문구가 사라진다', async () => {
    const user = userEvent.setup();
    enter('/jobs');
    await card(JOB.title);
    await openConditions(user);
    fireEvent.change(screen.getByLabelText('작업일 시작'), { target: { value: '2026-12-20' } });
    fireEvent.change(screen.getByLabelText('작업일 종료'), { target: { value: '2026-12-10' } });
    await user.click(screen.getByRole('button', { name: '검색' }));
    await screen.findByText(RANGE_MESSAGE);

    fireEvent.change(screen.getByLabelText('작업일 종료'), { target: { value: '2026-12-25' } });

    expect(screen.queryByText(RANGE_MESSAGE)).not.toBeInTheDocument();
  });

  it('[JOB-03] Given URL 기간 오류로 문구가 보임, When 시작일을 종료일 앞으로 고침, Then 다음 제출 전에 문구가 사라진다', async () => {
    enter('/jobs?dateFrom=2026-12-20&dateTo=2026-12-10');
    await screen.findByText(RANGE_MESSAGE);

    fireEvent.change(screen.getByLabelText('작업일 시작'), { target: { value: '2026-12-01' } });

    expect(screen.queryByText(RANGE_MESSAGE)).not.toBeInTheDocument();
  });

  it('[JOB-03] Given 다음 쪽이 있음, When [더 보기], Then 받은 커서로 요청하고 행이 아래에 붙으며 끝에서는 버튼이 없다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      '/jobs?sort=wageDesc',
      pagedApi({ '': () => json(200, FIRST_PAGE), c1: () => json(200, LAST_PAGE) }),
    );
    await card(JOB.title);

    await user.click(screen.getByRole('button', { name: '더 보기' }));

    await card(NEXT_JOB.title);
    const titles = within(screen.getByRole('region', { name: '공고 목록' }))
      .getAllByRole('link')
      .map((link) => link.textContent);
    expect(titles).toEqual([JOB.title, NEXT_JOB.title]);
    expect(Object.fromEntries(searchRequests(fetchMock).at(-1) ?? [])).toEqual({
      sort: 'wageDesc',
      cursor: 'c1',
    });
    expect(screen.getByText('총 41건')).toBeVisible();
    expect(screen.queryByRole('button', { name: '더 보기' })).not.toBeInTheDocument();
    expect(currentLocation()).toBe('/jobs?sort=wageDesc');
  });

  it('[JOB-03] Given 다음 쪽에 이미 보인 공고가 섞임, When [더 보기], Then 같은 공고를 한 번만 보인다', async () => {
    const user = userEvent.setup();
    enter(
      '/jobs',
      pagedApi({
        '': () => json(200, FIRST_PAGE),
        c1: () => json(200, { ...LAST_PAGE, content: [JOB, NEXT_JOB] }),
      }),
    );
    await card(JOB.title);

    await user.click(screen.getByRole('button', { name: '더 보기' }));

    await card(NEXT_JOB.title);
    expect(screen.getAllByRole('link', { name: JOB.title })).toHaveLength(1);
  });

  it('[JOB-03] Given 다음 쪽 조회가 실패, When [더 보기], Then 보던 행과 버튼이 남고 다시 누르면 이어서 보인다', async () => {
    const user = userEvent.setup();
    let fails = true;
    enter(
      '/jobs',
      pagedApi({
        '': () => json(200, FIRST_PAGE),
        c1: () =>
          fails
            ? json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] })
            : json(200, LAST_PAGE),
      }),
    );
    await card(JOB.title);

    await user.click(screen.getByRole('button', { name: '더 보기' }));

    expect(
      await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.', {}, { timeout: 3000 }),
    ).toBeVisible();
    expect(screen.getByRole('link', { name: JOB.title })).toBeVisible();
    fails = false;
    await user.click(screen.getByRole('button', { name: '더 보기' }));
    await card(NEXT_JOB.title);
  });

  it('[JOB-03] Given 건수가 상한에 닿음, When 렌더, Then "총 1,000건 이상"을 보인다', async () => {
    enter(
      '/jobs',
      searchApi(() => json(200, { ...FIRST_PAGE, totalElements: 1000, totalCapped: true })),
    );

    expect(await screen.findByText('총 1,000건 이상')).toBeVisible();
  });

  it('[JOB-03] Given 검색어로 살핀 범위에 맞는 공고가 없고 더 남음, When [더 보기], Then 이어서 찾은 공고가 보이고 안내가 사라진다', async () => {
    const notice = /여기까지는 맞는 공고가 없어요/;
    const user = userEvent.setup();
    enter(
      '/jobs?keyword=샤인',
      pagedApi({
        '': () => json(200, { content: [], nextCursor: 'c1', totalElements: 0, totalCapped: true }),
        c1: () => json(200, LAST_PAGE),
      }),
    );
    expect(await screen.findByText(notice)).toBeVisible();
    expect(screen.queryByText('조건에 맞는 공고가 없어요.')).not.toBeInTheDocument();
    expect(screen.queryByText(/^총 0건/)).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '더 보기' }));

    await card(NEXT_JOB.title);
    expect(screen.queryByText(notice)).not.toBeInTheDocument();
  });

  it('[JOB-03] Given 첫 쪽에 공고가 있고 이어 찾은 두 범위가 비어 있음, When [더 보기]를 두 번, Then 보던 공고와 안내와 버튼이 함께 남는다', async () => {
    const notice = /여기까지는 맞는 공고가 없어요/;
    const user = userEvent.setup();
    const empty = {
      content: [],
      totalElements: null,
      totalCapped: null,
    } satisfies components['schemas']['CountedCursorPageJobSummary'];
    const { fetchMock } = enter(
      '/jobs?keyword=샤인',
      pagedApi({
        '': () => json(200, { ...FIRST_PAGE, totalElements: 1, totalCapped: true }),
        c1: () => json(200, { ...empty, nextCursor: 'c2' }),
        c2: () => json(200, { ...empty, nextCursor: 'c3' }),
      }),
    );
    await card(JOB.title);
    expect(screen.queryByText(notice)).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '더 보기' }));
    expect(await screen.findByText(notice)).toBeVisible();
    await user.click(screen.getByRole('button', { name: '더 보기' }));

    await waitFor(() => expect(searchRequests(fetchMock).at(-1)?.get('cursor')).toBe('c2'));
    expect(screen.getByRole('link', { name: JOB.title })).toBeVisible();
    expect(screen.getByText(notice)).toBeVisible();
    expect(screen.getByRole('button', { name: '더 보기' })).toBeVisible();
  });

  it('[JOB-03] Given 끝까지 이어서 찾아도 맞는 공고가 없음, When [더 보기], Then 빈 상태를 보인다', async () => {
    const user = userEvent.setup();
    enter(
      '/jobs?keyword=샤인',
      pagedApi({
        '': () => json(200, { content: [], nextCursor: 'c1', totalElements: 0, totalCapped: true }),
        c1: () => json(200, { ...LAST_PAGE, content: [] }),
      }),
    );

    await user.click(await screen.findByRole('button', { name: '더 보기' }));

    expect(await screen.findByText('조건에 맞는 공고가 없어요.')).toBeVisible();
  });

  it('[JOB-08] Given 가까운순 목록이 상한에서 끝남, When 렌더, Then 1,000건까지만 보인다는 안내가 있다', async () => {
    const notice = /가까운순은 1,000건까지만 보여요/;
    enter(
      '/jobs?lat=37.5&lng=127&sort=distanceAsc',
      searchApi(() => json(200, { ...page([JOB]), totalElements: 1000, totalCapped: true })),
      'USER',
    );

    expect(await screen.findByText(notice)).toBeVisible();
  });

  it('[JOB-03] Given [더 보기]로 두 쪽을 보고 공고에 들어감, When 뒤로 가기, Then 두 쪽의 행과 스크롤 위치가 돌아온다', async () => {
    const user = userEvent.setup();
    const { router } = enter(
      '/jobs',
      pagedApi({ '': () => json(200, FIRST_PAGE), c1: () => json(200, LAST_PAGE) }),
    );
    await card(JOB.title);
    await user.click(screen.getByRole('button', { name: '더 보기' }));
    await card(NEXT_JOB.title);
    const main = screen.getByRole('main');
    main.scrollTop = 640;
    fireEvent.scroll(main);

    await user.click(screen.getByRole('link', { name: NEXT_JOB.title }));
    await waitFor(() => expect(currentLocation()).toBe('/jobs/102'));
    main.scrollTop = 0;
    await act(() => router.navigate(-1));

    expect(screen.getByRole('link', { name: JOB.title })).toBeVisible();
    expect(screen.getByRole('link', { name: NEXT_JOB.title })).toBeVisible();
    expect(screen.getByRole('main').scrollTop).toBe(640);
  });

  it('[JOB-03] Given 목록을 스크롤하지 않고 공고에 들어가 아래로 내림, When 뒤로 가기, Then 목록은 맨 위에서 보인다', async () => {
    const user = userEvent.setup();
    const { router } = enter('/jobs');
    await card(JOB.title);
    await act(() => router.navigate('/jobs?sort=wageDesc'));
    await user.click(await screen.findByRole('link', { name: JOB.title }));
    await waitFor(() => expect(currentLocation()).toBe('/jobs/101'));
    screen.getByRole('main').scrollTop = 500;

    await act(() => router.navigate(-1));

    expect(await screen.findByRole('link', { name: JOB.title })).toBeVisible();
    expect(screen.getByRole('main').scrollTop).toBe(0);
  });

  it('[JOB-03] Given URL regionCode가 코드 목록에 없는 값, When 렌더, Then regionCode를 보내지 않고 오류를 보이지 않는다', async () => {
    const { fetchMock } = enter('/jobs?regionCode=99');

    await card(JOB.title);

    expect(searchRequests(fetchMock).map((params) => params.has('regionCode'))).toEqual([false]);
    expect(queryAlert()).not.toBeInTheDocument();
    expect(screen.queryByText(/다시 시도/)).not.toBeInTheDocument();
  });

  it('[JOB-03] Given 검색 화면, When 범위 "작성자"를 고르고 검색어 입력 후 Enter, Then URL에 keyword, searchType=poster, page 1이 쓰이고 요청에 같은 값이 간다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/jobs?sort=wageDesc&page=3', searchApi(), 'USER');
    await card(JOB.title);
    await openConditions(user);

    await pickOption(user, '검색 범위', '작성자');
    await user.type(screen.getByRole('searchbox', { name: '검색어' }), '샤인농장{Enter}');

    await waitFor(() =>
      expect(Object.fromEntries(searchParams())).toEqual({
        sort: 'wageDesc',
        keyword: '샤인농장',
        searchType: 'poster',
      }),
    );
    await waitFor(() =>
      expect(searchRequests(fetchMock).map((params) => Object.fromEntries(params))).toContainEqual({
        sort: 'wageDesc',
        keyword: '샤인농장',
        searchType: 'poster',
      }),
    );
  });

  it('[PRV-02] Given 비로그인과 URL의 searchType=poster, When 열기, Then 범위에 작성자가 없고 요청에 searchType을 넣지 않는다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/jobs?keyword=김농부&searchType=poster');
    await card(JOB.title);
    await openConditions(user);

    expect(searchRequests(fetchMock).map((params) => Object.fromEntries(params))).toEqual([
      { keyword: '김농부' },
    ]);
    await user.click(screen.getByRole('combobox', { name: '검색 범위' }));
    expect(screen.getByRole('option', { name: '제목' })).toBeVisible();
    expect(screen.queryByRole('option', { name: '작성자' })).toBeNull();
  });

  it('[JOB-03] Given 처음 연 화면, When 렌더, Then 검색 조건 영역은 접혀 있고 [검색 조건]의 aria-expanded가 false다', async () => {
    const user = userEvent.setup();
    enter('/jobs');
    await card(JOB.title);

    const toggle = screen.getByRole('button', { name: '검색 조건' });

    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    expect(screen.getByLabelText('작업일 시작')).not.toBeVisible();
    await user.click(toggle);
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(document.getElementById(toggle.getAttribute('aria-controls') ?? '')).toContainElement(
      screen.getByLabelText('작업일 시작'),
    );
    expect(screen.getByLabelText('작업일 시작')).toBeVisible();
    expect(screen.getByRole('searchbox', { name: '검색어' })).not.toHaveAttribute('placeholder');
    expect(screen.getByRole('searchbox', { name: '검색어' })).toHaveAttribute('maxlength', '50');
    expect(screen.getByRole('combobox', { name: '검색 범위' })).toHaveTextContent('전체');
  });

  it('[JOB-03] Given URL에 regionCode·minWage, When 렌더, Then 칩 "지역: 경북", "최소 하루 급여: 100,000원"이 보이고 조건 수는 지역을 뺀 1이다', async () => {
    enter('/jobs?regionCode=47&minWage=100000');
    await card(JOB.title);

    expect(screen.getByText('지역: 경북')).toBeVisible();
    expect(screen.getByText('최소 하루 급여: 100,000원')).toBeVisible();
    expect(screen.getByRole('button', { name: '검색 조건 1' })).toBeVisible();
  });

  it('[JOB-03] Given 칩 두 개, When 한 칩의 [x], Then 그 키만 URL에서 빠지고 page 1로 다시 요청한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/jobs?regionCode=47&minWage=100000&page=2');
    await card(JOB.title);

    await user.click(screen.getByRole('button', { name: '지역: 경북 조건 지우기' }));

    await waitFor(() => expect(Object.fromEntries(searchParams())).toEqual({ minWage: '100000' }));
    await waitFor(() =>
      expect(searchRequests(fetchMock).map((params) => Object.fromEntries(params))).toContainEqual({
        minWage: '100000',
      }),
    );
    expect(screen.queryByText('지역: 경북')).not.toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: /^지역/ })).toBeVisible();
  });

  it('[JOB-03] Given searchType=title이고 0건, When 렌더, Then [전체 범위에서 찾기]가 보이고 누르면 searchType만 빠진다', async () => {
    const user = userEvent.setup();
    enter(
      '/jobs?keyword=샤인&searchType=title&sort=wageDesc&page=2',
      searchApi(() => json(200, page([]))),
    );
    const list = within(await screen.findByRole('region', { name: '공고 목록' }));

    await user.click(await list.findByRole('link', { name: '전체 범위에서 찾기' }));

    await waitFor(() =>
      expect(Object.fromEntries(searchParams())).toEqual({ keyword: '샤인', sort: 'wageDesc' }),
    );
    await openConditions(user);
    expect(screen.getByRole('combobox', { name: '검색 범위' })).toHaveTextContent('전체');
  });

  it('[JOB-03] Given 범위가 전체인 0건, When 렌더, Then [전체 범위에서 찾기]는 없다', async () => {
    enter(
      '/jobs?keyword=샤인',
      searchApi(() => json(200, page([]))),
    );
    const list = within(await screen.findByRole('region', { name: '공고 목록' }));

    expect(await list.findByRole('link', { name: '초기화' })).toBeVisible();
    expect(list.queryByRole('link', { name: '전체 범위에서 찾기' })).not.toBeInTheDocument();
  });

  it('[JOB-03] Given URL searchType=bad·51자 keyword, When 렌더, Then 그 키를 무시하고 요청한다', async () => {
    const { fetchMock } = enter(`/jobs?searchType=bad&keyword=${'가'.repeat(51)}`);

    await card(JOB.title);

    expect(searchRequests(fetchMock).map((params) => Object.fromEntries(params))).toEqual([{}]);
  });

  it('[JOB-03] Given 조건 영역에 기간 오류, When [검색], Then 요청하지 않고 영역이 펼쳐진 채 문구가 보인다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/jobs');
    await card(JOB.title);
    await user.click(screen.getByRole('button', { name: '검색 조건' }));
    fireEvent.change(screen.getByLabelText('작업일 시작'), { target: { value: '2026-12-20' } });
    fireEvent.change(screen.getByLabelText('작업일 종료'), { target: { value: '2026-12-10' } });

    await user.click(screen.getByRole('button', { name: '검색' }));

    expect(await screen.findByText(RANGE_MESSAGE)).toBeVisible();
    expect(screen.getByRole('button', { name: '검색 조건' })).toHaveAttribute(
      'aria-expanded',
      'true',
    );
    expect(currentLocation()).toBe('/jobs');
    expect(searchRequests(fetchMock)).toHaveLength(1);
  });

  it('[JOB-03] Given 검색어를 공백으로 지우고, When Enter, Then URL에서 keyword와 searchType이 빠진다', async () => {
    const user = userEvent.setup();
    enter('/jobs?keyword=샤인&searchType=title');
    await card(JOB.title);
    await openConditions(user);

    await user.clear(screen.getByRole('searchbox', { name: '검색어' }));
    await user.type(screen.getByRole('searchbox', { name: '검색어' }), '   {Enter}');

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
  });

  it('[JOB-03] Given 검색 조건 영역이 펼쳐짐, When [초기화], Then 영역이 접히고 쿼리가 지워진다', async () => {
    const user = userEvent.setup();
    enter('/jobs?keyword=샤인&minWage=100000');
    await card(JOB.title);
    await user.click(screen.getByRole('button', { name: '검색 조건 2' }));

    await user.click(screen.getByRole('button', { name: '초기화' }));

    await waitFor(() => expect(currentLocation()).toBe('/jobs'));
    expect(screen.getByRole('button', { name: '검색 조건' })).toHaveAttribute(
      'aria-expanded',
      'false',
    );
    await openConditions(user);
    expect(screen.getByRole('searchbox', { name: '검색어' })).toHaveValue('');
  });

  it('[JOB-03] Given URL 기간 오류로 영역이 펼쳐짐, When [검색 조건], Then 영역이 접히고 aria-expanded가 false이며 다시 누르면 펼쳐진다', async () => {
    const user = userEvent.setup();
    enter('/jobs?dateFrom=2026-12-20&dateTo=2026-12-10');
    const toggle = await screen.findByRole('button', { name: /^검색 조건/ });
    expect(toggle).toHaveAttribute('aria-expanded', 'true');

    await user.click(toggle);

    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    expect(screen.getByLabelText('작업일 시작')).not.toBeVisible();

    await user.click(toggle);

    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByLabelText('작업일 시작')).toBeVisible();
  });

  it('[JOB-03] Given URL searchType=all, When 렌더, Then 요청에 searchType이 없다', async () => {
    const { fetchMock } = enter('/jobs?keyword=사과&searchType=all');

    await card(JOB.title);

    expect(searchRequests(fetchMock).map((params) => Object.fromEntries(params))).toEqual([
      { keyword: '사과' },
    ]);
  });

  it('[JOB-03] Given 검색어 입력에 포커스, When Enter로 검색, Then 같은 입력에 포커스가 남는다', async () => {
    const user = userEvent.setup();
    enter('/jobs');
    await card(JOB.title);
    await openConditions(user);
    const box = screen.getByRole('searchbox', { name: '검색어' });

    await user.type(box, '사과{Enter}');
    await waitFor(() => expect(searchParams().get('keyword')).toBe('사과'));

    expect(screen.getByRole('searchbox', { name: '검색어' })).toBe(box);
    expect(box).toHaveFocus();
  });

  it('[JOB-03] Given 서버가 dateFrom을 INVALID_INPUT으로 거절, When 렌더, Then 작업일 시작 아래에 서버 문구가 보이고 오류 영역과 포커스 이동은 없다', async () => {
    const message = '선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.';
    enter(
      '/jobs?dateFrom=0999-01-01',
      searchApi(() =>
        json(400, {
          code: 'INVALID_INPUT',
          message: '입력값을 확인해 주세요.',
          fieldErrors: [{ field: 'dateFrom', message }],
        }),
      ),
    );

    const input = await screen.findByLabelText('작업일 시작');

    await waitFor(() => expect(input).toHaveAccessibleDescription(message));
    expect(input).toBeVisible();
    expect(screen.queryByRole('button', { name: '다시 시도' })).not.toBeInTheDocument();
    expect(input).not.toHaveFocus();
  });

  it('[JOB-03] Given 검색어가 있고 범위가 제목인 0건, When 렌더, Then [초기화]와 [전체 범위에서 찾기]가 같은 묶음에 나란히 있다', async () => {
    enter(
      '/jobs?keyword=샤인&searchType=title',
      searchApi(() => json(200, page([]))),
    );
    const list = within(await screen.findByRole('region', { name: '공고 목록' }));

    const reset = await list.findByRole('link', { name: '초기화' });
    const widen = list.getByRole('link', { name: '전체 범위에서 찾기' });

    expect(reset).toBeVisible();
    expect(widen).toBeVisible();
  });

  it('[JOB-03] Given 품목과 작업 종류 칩, When 여러 칩을 켜고 끔, Then 쉼표 목록이 바로 URL에 쓰이고 page가 1이 된다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/jobs?page=3');
    await card(JOB.title);

    await toggleOption(user, '품목', '과수');
    await toggleOption(user, '품목', '채소');
    await toggleOption(user, '작업 종류', '수확');

    await waitFor(() =>
      expect(Object.fromEntries(searchParams())).toEqual({
        cropCode: 'FRUIT,VEGETABLE',
        workTypeCode: 'HARVEST',
      }),
    );
    await waitFor(() =>
      expect(searchRequests(fetchMock).map((params) => Object.fromEntries(params))).toContainEqual({
        cropCode: 'FRUIT,VEGETABLE',
        workTypeCode: 'HARVEST',
      }),
    );
    await toggleOption(user, '품목', '과수');
    await waitFor(() => expect(searchParams().get('cropCode')).toBe('VEGETABLE'));
  });

  it('[JOB-03] Given 검색어를 치고 [검색]을 누르지 않음, When 품목을 고름, Then 검색어도 함께 조건이 된다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/jobs');
    await card(JOB.title);
    await openConditions(user);

    await user.type(screen.getByRole('searchbox', { name: '검색어' }), '사과');
    await toggleOption(user, '품목', '과수');

    await waitFor(() => expect(searchParams().get('cropCode')).toBe('FRUIT'));
    expect(searchParams().get('keyword')).toBe('사과');
    await waitFor(() => expect(searchRequests(fetchMock).at(-1)?.get('keyword')).toBe('사과'));
    expect(screen.getByRole('searchbox', { name: '검색어' })).toHaveValue('사과');
  });

  it('[JOB-03] Given 검색어와 거꾸로 된 기간을 넣고 조건 영역을 접음, When 품목을 고름, Then 품목만 조건이 되고 입력은 남으며 영역이 펴져 기간 문구가 보인다', async () => {
    const user = userEvent.setup();
    enter('/jobs');
    await card(JOB.title);
    await openConditions(user);
    await user.type(screen.getByRole('searchbox', { name: '검색어' }), '사과');
    fireEvent.change(screen.getByLabelText('작업일 시작'), { target: { value: '2026-12-12' } });
    fireEvent.change(screen.getByLabelText('작업일 종료'), { target: { value: '2026-12-10' } });
    fireEvent.change(screen.getByLabelText('최소 하루 급여'), { target: { value: 'abc' } });
    await openConditions(user);

    await toggleOption(user, '품목', '과수');

    await waitFor(() => expect(currentLocation()).toBe('/jobs?cropCode=FRUIT'));
    expect(screen.getByText(RANGE_MESSAGE)).toBeVisible();
    expect(screen.getByRole('searchbox', { name: '검색어' })).toHaveValue('사과');
    expect(screen.getByLabelText('작업일 시작')).toHaveValue('2026-12-12');
    expect(screen.getByText('0 이상의 숫자만 입력하세요.')).toBeVisible();
  });

  it('[JOB-03] Given 지역 선택, When 두 지역을 고름, Then 선택 수가 보이고 URL regionCode에 둘 다 쓰인다', async () => {
    const user = userEvent.setup();
    enter('/jobs');
    await card(JOB.title);
    await toggleOption(user, '지역', '경북');
    await toggleOption(user, '지역', '전남');

    await waitFor(() => expect(searchParams().get('regionCode')).toBe('46,47'));
    expect(screen.getByRole('combobox', { name: /^지역/ })).toHaveTextContent('지역 2');
  });

  it('[JOB-03] Given URL regionCode에 목록 밖 값이 섞임, When 렌더, Then 있는 코드만 요청에 보낸다', async () => {
    const { fetchMock } = enter('/jobs?regionCode=99,47&cropCode=NOPE');

    await card(JOB.title);

    expect(searchRequests(fetchMock).map((params) => Object.fromEntries(params))).toEqual([
      { regionCode: '47' },
    ]);
  });

  it('[JOB-03] Given 공고 목록 응답, When 렌더, Then 제목이 공고 목록이고 카드에 종류 글자 "공고"는 없다', async () => {
    enter('/jobs');

    const item = within(await card(JOB.title));

    expect(screen.getByRole('heading', { level: 1, name: '공고 목록' })).toBeVisible();
    expect(item.queryByText('공고')).toBeNull();
  });
});

describe('일자리 찾기 /jobs 좁은 화면', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-03] Given 좁은 화면, When 공고 목록을 엶, Then 날짜 줄과 필터 버튼이 바로 보이고 [필터] 접기 버튼은 없다', async () => {
    stubScreen(true);
    enter('/jobs', searchApi(), 'USER');
    await card(JOB.title);

    expect(
      within(screen.getByRole('group', { name: '작업일' })).getAllByRole('button'),
    ).toHaveLength(14);
    expect(screen.getByRole('combobox', { name: '급여' })).toBeVisible();
    expect(screen.getByRole('combobox', { name: /^품목/ })).toBeVisible();
    expect(screen.getByRole('button', { name: '검색 조건' })).toBeVisible();
    expect(screen.getByRole('button', { name: '내 위치에서 찾기' })).toBeVisible();
    expect(screen.queryByRole('button', { name: /^필터/ })).toBeNull();
  });

  it('[JOB-03] Given 좁은 화면에서 URL 기간이 틀림, When 렌더, Then 검색 조건 영역이 펴지고 기간 문구가 보인다', async () => {
    stubScreen(true);
    enter('/jobs?dateFrom=2026-12-20&dateTo=2026-12-10');

    expect(await screen.findByText(RANGE_MESSAGE)).toBeVisible();
    expect(screen.getByRole('button', { name: /^검색 조건/ })).toHaveAttribute(
      'aria-expanded',
      'true',
    );
    expect(screen.getByLabelText('작업일 시작')).toBeVisible();
  });
});

describe('일자리 찾기 목록 전환', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  function slowSecondSearch(release: { current: () => void }): ApiHandler {
    let calls = 0;
    return ({ method, url }) => {
      const code = /^\/api\/codes\/(\w+)$/.exec(url)?.[1];
      if (method === 'GET' && code !== undefined && code in CODES) {
        return Promise.resolve(json(200, CODES[code]));
      }
      if (method === 'GET' && hasQuery(url, '/api/jobs/date-counts')) {
        return Promise.resolve(json(200, []));
      }
      if (method === 'GET' && hasQuery(url, '/api/jobs')) {
        calls += 1;
        const body = page([JOB]);
        if (calls === 1) {
          return Promise.resolve(json(200, body));
        }
        const next = {
          ...body,
          content: [{ ...JOB, id: 102, title: '배 수확 일손' }],
        } satisfies components['schemas']['CountedCursorPageJobSummary'];
        return new Promise((resolve) => {
          release.current = () => resolve(json(200, next));
        });
      }
      return undefined;
    };
  }

  it('(ID 없음) Given 최신순 목록, When 하루 급여 높은순을 받는 중, Then 이전 행이 남고 aria-busy와 "불러오는 중이에요."가 보이며 도착하면 새 행으로 바뀐다', async () => {
    const user = userEvent.setup();
    const release = { current: vi.fn() };
    enter('/jobs', slowSecondSearch(release));
    await card(JOB.title);

    await pickOption(user, '정렬', '하루 급여 높은순');

    expect(await screen.findByText('불러오는 중이에요.')).toBeVisible();
    expect(screen.getByRole('link', { name: JOB.title })).toBeVisible();
    expect(
      screen.getByRole('link', { name: JOB.title }).closest('[aria-busy="true"]'),
    ).not.toBeNull();
    release.current();
    expect(await screen.findByRole('link', { name: '배 수확 일손' })).toBeVisible();
    expect(screen.queryByRole('link', { name: JOB.title })).not.toBeInTheDocument();
    expect(screen.queryByText('불러오는 중이에요.')).not.toBeInTheDocument();
  });
});

describe('일자리 찾기 /jobs 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-03] Given 받은 공고 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter('/jobs');
    await card(JOB.title);

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(await card(JOB.title)).toBeVisible();
  });
});

describe('일자리 찾기 /jobs 코드 조회 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-03] Given 지역·품목 코드 조회가 실패하고 URL에 지역 조건이 있음, When /jobs 진입, Then 목록은 보이고 두 필터만 끄며 URL 값으로 조회한다', async () => {
    const { fetchMock } = enter(
      '/jobs?regionCode=47,46&workTypeCode=HARVEST,NONE',
      withFailingCodes(new Set(['REGION', 'CROP']), searchApi()),
    );

    expect(await card(JOB.title)).toBeVisible();
    expect(
      screen.getByText('품목, 지역 목록을 불러오지 못해 지금은 고를 수 없어요.'),
    ).toBeVisible();
    expect(screen.getByRole('combobox', { name: /^지역/ })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(screen.getByRole('combobox', { name: /^품목/ })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(screen.getByRole('combobox', { name: /^작업 종류/ })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
    const [sent] = searchRequests(fetchMock);
    expect(sent?.get('regionCode')).toBe('47,46');
    expect(sent?.get('workTypeCode')).toBe('HARVEST');
  });

  it('[JOB-03] Given 고를 수 없는 지역 조건 2개가 적용됨, When [지역 조건 2개 지우기], Then 지역 없이 다시 조회한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      '/jobs?regionCode=47,46',
      withFailingCodes(new Set(['REGION']), searchApi()),
    );
    await card(JOB.title);

    await user.click(screen.getByRole('button', { name: '지역 조건 2개 지우기' }));

    await waitFor(() => expect(searchRequests(fetchMock)).toHaveLength(2));
    expect(searchRequests(fetchMock)[1]?.has('regionCode')).toBe(false);
    expect(searchParams().has('regionCode')).toBe(false);
  });

  it('[JOB-03] Given 지역 코드 조회 실패, When [다시 시도]가 성공, Then 목록을 유지한 채 필터가 켜지고 안내가 사라진다', async () => {
    const user = userEvent.setup();
    const failing = new Set(['REGION']);
    enter('/jobs', withFailingCodes(failing, searchApi()));
    const row = await card(JOB.title);
    failing.clear();

    await user.click(screen.getByRole('button', { name: '다시 시도' }));

    await waitFor(() =>
      expect(screen.getByRole('combobox', { name: /^지역/ })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );
    expect(screen.queryByText(/지금은 고를 수 없어요/)).not.toBeInTheDocument();
    expect(row).toBeInTheDocument();
  });
});
