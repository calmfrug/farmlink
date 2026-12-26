import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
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
  WORK_TYPE: [codeItem('WORK_TYPE', 'HARVEST', '수확')],
};

const FIRST = {
  id: 1,
  title: '사과 수확 경험 많아요',
  status: 'OPEN',
  regionCode: '47',
  regionName: '경북',
  workTypeCode: 'HARVEST',
  workTypeName: '수확',
  desiredWage: 120000,
  desiredWageType: 'DAILY',
  availableDayCount: 6,
  firstAvailableDate: '2099-12-10',
  lastAvailableDate: '2099-12-20',
  inProgress: true,
  createdAt: '2099-12-01T09:40:00+09:00',
  seeker: {
    id: 7,
    name: '김철수',
    gradeCode: 'GOOD',
    avgRating: 4.7,
    completedCount: 15,
    noShowCount90d: 0,
  },
} satisfies components['schemas']['SeekerPostSummary'];

const SECOND = {
  ...FIRST,
  id: 2,
  title: '아무 일이나 합니다',
  workTypeCode: null,
  workTypeName: null,
  desiredWage: 12000,
  desiredWageType: 'HOURLY',
  seeker: {
    id: 8,
    name: '이영희',
    gradeCode: 'SPROUT',
    avgRating: null,
    completedCount: 0,
    noShowCount90d: 2,
  },
} satisfies components['schemas']['SeekerPostSummary'];

function page<T>(content: readonly T[]) {
  return { content: [...content], nextCursor: null } satisfies {
    content: T[];
  } & Pick<components['schemas']['CursorPageSeekerPostSummary'], 'nextCursor'>;
}

function searchApi(
  posts: components['schemas']['SeekerPostSummary'][] = [FIRST, SECOND],
): ApiHandler {
  return ({ method, url }) => {
    const code = /^\/api\/codes\/(\w+)$/.exec(url)?.[1];
    if (method === 'GET' && code !== undefined && code in CODES) {
      return Promise.resolve(json(200, CODES[code]));
    }
    if (method === 'GET' && hasQuery(url, '/api/seeker-posts')) {
      return Promise.resolve(json(200, page(posts)));
    }
    if (method === 'GET' && url === '/api/jobs/mine/open-dates') {
      return Promise.resolve(json(200, { jobPostId: null, jobTitle: null, dates: [] }));
    }
    return undefined;
  };
}

const OPEN_DATES_LABEL = '내 공고에 자리가 남은 날에 올 수 있는 사람만';

function openDatesApi(): ApiHandler {
  const dates = ['2099-12-28', '2099-12-31'];
  return (request) => {
    if (request.url === '/api/jobs/mine/open-dates') {
      return Promise.resolve(json(200, { jobPostId: 9, jobTitle: '딸기 하우스', dates }));
    }
    const isMatched = new URLSearchParams(request.url.split('?')[1]).has('availableOn');
    return searchApi(isMatched ? [{ ...FIRST, matchedDates: dates }] : undefined)(request);
  };
}

function codesPending(): ApiHandler {
  const other = searchApi();
  return (request) =>
    request.url.startsWith('/api/codes/') ? new Promise<Response>(() => {}) : other(request);
}

function enter(path: string, session: Session = 'USER', handle: ApiHandler = searchApi()) {
  return renderAt({ path, session, routes: <AppRoutes />, handle });
}

function searchRequests(fetchMock: Parameters<typeof requestsOf>[0]): URLSearchParams[] {
  return requestsOf(fetchMock)
    .filter((request) => request.startsWith('GET /api/seeker-posts?'))
    .map((request) => new URLSearchParams(request.slice('GET /api/seeker-posts?'.length)));
}

async function openConditions(user: ReturnType<typeof userEvent.setup>): Promise<void> {
  await user.click(screen.getByRole('button', { name: /^검색 조건/ }));
}

async function card(title: string): Promise<HTMLElement> {
  const link = await screen.findByRole('link', { name: title });
  const item = link.closest('li');
  if (item === null) {
    throw new Error('카드가 목록 항목 안에 없습니다.');
  }
  return item;
}

describe('작업자 찾기 /seekers', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-02] Given 코드 응답이 오지 않음, When 코드 조건 없이 진입, Then 목록이 먼저 보이고 조건 오류 안내가 없다', async () => {
    enter('/seekers', 'USER', codesPending());

    expect(await card(FIRST.title)).toBeVisible();
    expect(
      screen.queryByText(/목록을 불러오지 못해 지금은 고를 수 없어요/),
    ).not.toBeInTheDocument();
  });

  it('[SEK-02] Given 코드 응답이 오지 않음, When 코드 조건이 있는 주소로 진입, Then 코드를 받을 때까지 목록을 요청하지 않는다', async () => {
    const { fetchMock } = enter('/seekers?regionCode=47', 'USER', codesPending());

    await waitFor(() => expect(requestsOf(fetchMock)).toContain('GET /api/codes/REGION'));
    await flushQueryNotifications();

    expect(searchRequests(fetchMock)).toEqual([]);
  });

  it('[SEK-02] Given 검색 결과 2건, When /seekers 진입, Then 카드에 제목, 지역, 작업 종류, 방식에 맞는 희망 급여, 날짜 범위, 구직자 이름·등급 배지·평점·완료·노쇼가 보인다', async () => {
    enter('/seekers');

    const first = within(await card(FIRST.title));
    const second = within(await card(SECOND.title));

    expect(first.getByRole('link', { name: FIRST.title })).toHaveAttribute('href', '/seekers/1');
    expect(first.getByText('경북')).toBeVisible();
    expect(first.getByText('수확')).toBeVisible();
    expect(first.getByText('희망 일당')).toBeVisible();
    expect(first.getByText('120,000원')).toBeVisible();
    expect(first.getByText('12월 10일 ~ 12월 20일 중 6일')).toBeVisible();
    expect(first.getByText(/김철수/)).toBeVisible();
    expect(first.getByText('우수')).toBeVisible();
    expect(first.getByText('4.7')).toBeVisible();
    expect(first.getByText('15번 일함')).toBeVisible();
    expect(first.queryByText(/노쇼/)).not.toBeInTheDocument();
    expect(second.getByText('희망 시급')).toBeVisible();
    expect(second.getByText('12,000원')).toBeVisible();
    expect(second.getByText('작업 무관')).toBeVisible();
    expect(second.queryByText('평점')).not.toBeInTheDocument();
    expect(second.getByText('노쇼 2번')).toBeVisible();
  });

  it('[SEK-02] Given 필터 변경, When 지역·날짜 시작·날짜 종료·희망 일당을 바꿈, Then URL 키가 바뀌고 page 없이 같은 조건으로 다시 조회한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers?page=3');
    await card(FIRST.title);

    await toggleOption(user, '지역', '경북');
    await waitFor(() => expect(currentLocation()).toBe('/seekers?regionCode=47'));
    await openConditions(user);
    fireEvent.change(screen.getByLabelText('날짜 시작'), { target: { value: '2099-12-10' } });
    fireEvent.change(screen.getByLabelText('날짜 종료'), { target: { value: '2099-12-15' } });
    await user.type(screen.getByLabelText('희망 일당(원 이하)'), '100000');
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() => {
      expect(currentLocation()).toBe(
        '/seekers?regionCode=47&dateFrom=2099-12-10&dateTo=2099-12-15&maxWage=100000',
      );
    });
    await waitFor(() => {
      const last = searchRequests(fetchMock).at(-1);
      expect(last?.has('page')).toBe(false);
      expect(last?.get('regionCode')).toBe('47');
      expect(last?.get('dateFrom')).toBe('2099-12-10');
      expect(last?.get('dateTo')).toBe('2099-12-15');
      expect(last?.get('maxWage')).toBe('100000');
      expect(last?.get('wageType')).toBe('DAILY');
      expect(last?.has('date')).toBe(false);
    });
  });

  it('[SEK-02] Given 검색 화면, When 범위 "작성자"를 고르고 검색어를 넣은 뒤 Enter, Then URL에 keyword, searchType=seeker가 쓰이고 page 없이 같은 값을 요청한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers?page=3');
    await card(FIRST.title);

    await openConditions(user);
    await user.click(screen.getByRole('combobox', { name: '검색 범위' }));
    await user.click(await screen.findByRole('option', { name: '작성자' }));
    await user.type(screen.getByRole('searchbox', { name: '검색어' }), '김철수{Enter}');

    await waitFor(() => {
      expect(currentLocation()).toBe(
        '/seekers?keyword=%EA%B9%80%EC%B2%A0%EC%88%98&searchType=seeker',
      );
    });
    await waitFor(() => {
      const last = searchRequests(fetchMock).at(-1);
      expect(last?.has('page')).toBe(false);
      expect(last?.get('keyword')).toBe('김철수');
      expect(last?.get('searchType')).toBe('seeker');
    });
  });

  it('[SEK-02] Given 날짜 시작 > 날짜 종료, When [검색], Then 요청하지 않고 "날짜 종료" 아래에 기간 문구가 보인다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers');
    await card(FIRST.title);
    const before = searchRequests(fetchMock).length;

    fireEvent.change(screen.getByLabelText('날짜 시작'), { target: { value: '2099-12-15' } });
    fireEvent.change(screen.getByLabelText('날짜 종료'), { target: { value: '2099-12-10' } });
    await user.click(screen.getByRole('button', { name: '검색' }));

    expect(
      await screen.findByText('시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.'),
    ).toBeVisible();
    expect(screen.getByLabelText('날짜 종료')).toHaveAccessibleDescription(
      '시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.',
    );
    expect(searchRequests(fetchMock)).toHaveLength(before);
    expect(currentLocation()).toBe('/seekers');
  });

  it('[SEK-02] Given URL에 dateFrom·dateTo, When 렌더, Then 두 입력에 값이 채워지고 같은 값으로 요청한다', async () => {
    const { fetchMock } = enter('/seekers?dateFrom=2099-12-10&dateTo=2099-12-15');
    await card(FIRST.title);

    expect(screen.getByLabelText('날짜 시작')).toHaveValue('2099년 12월 10일');
    expect(screen.getByLabelText('날짜 종료')).toHaveValue('2099년 12월 15일');
    const last = searchRequests(fetchMock).at(-1);
    expect(last?.get('dateFrom')).toBe('2099-12-10');
    expect(last?.get('dateTo')).toBe('2099-12-15');
  });

  it('[SEK-02] Given URL searchType=bad, 51자 keyword, When 렌더, Then 둘을 무시하고 요청한다', async () => {
    const { fetchMock } = enter(`/seekers?searchType=bad&keyword=${'가'.repeat(51)}`);
    await card(FIRST.title);

    const requests = searchRequests(fetchMock);
    expect(requests.length).toBeGreaterThan(0);
    for (const request of requests) {
      expect(request.has('searchType')).toBe(false);
      expect(request.has('keyword')).toBe(false);
    }
  });

  it('[SEK-02] Given URL 기간이 dateFrom > dateTo, When 렌더, Then 요청하지 않고 "날짜 종료" 아래에 기간 문구가 보인다', async () => {
    const { fetchMock } = enter('/seekers?dateFrom=2099-12-15&dateTo=2099-12-10');

    expect(
      await screen.findByText('시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.'),
    ).toBeVisible();
    expect(searchRequests(fetchMock)).toHaveLength(0);
  });

  it('[SEK-02] Given URL regionCode·workTypeCode가 코드 목록에 없음, When /seekers 진입, Then 코드 조회가 끝난 뒤 그 키 없이 조회하고 카드가 보인다', async () => {
    const { fetchMock } = enter('/seekers?regionCode=99&workTypeCode=NOPE');

    await card(FIRST.title);

    const requests = searchRequests(fetchMock);
    expect(requests.length).toBeGreaterThan(0);
    for (const request of requests) {
      expect(request.has('regionCode')).toBe(false);
      expect(request.has('workTypeCode')).toBe(false);
    }
  });

  it('[SEK-02] Given 희망 일당에 쉼표를 넣음, When 검색, Then 쉼표를 지운 값이 URL에 쓰인다', async () => {
    const user = userEvent.setup();
    enter('/seekers');
    await card(FIRST.title);

    await openConditions(user);
    await user.type(screen.getByLabelText('희망 일당(원 이하)'), '100,000');
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() => expect(currentLocation()).toBe('/seekers?maxWage=100000'));
  });

  it('[SEK-02] Given 희망 일당이 음수, When 검색, Then 5절 maxWage 문구가 보이고 URL이 바뀌지 않는다', async () => {
    const user = userEvent.setup();
    enter('/seekers');
    await card(FIRST.title);

    await openConditions(user);
    await user.type(screen.getByLabelText('희망 일당(원 이하)'), '-5');
    await user.click(screen.getByRole('button', { name: '검색' }));

    expect(await screen.findByText('희망 급여는 0 이상으로 입력해 주세요.')).toBeVisible();
    expect(currentLocation()).toBe('/seekers');
  });

  it.each([
    ['/seekers', '아직 올라온 구직 글이 없어요.'],
    ['/seekers?regionCode=47', '조건에 맞는 구직 글이 없어요.'],
  ])('[SEK-02] Given 0건, When %s 목록, Then 빈 상태 문구 "%s"가 보인다', async (path, message) => {
    enter(path, 'USER', searchApi([]));

    expect(await screen.findByText(message)).toBeVisible();
  });

  it('[SEK-02] Given 비로그인, When /seekers 진입, Then /login?next=/seekers로 간다. ADMIN은 볼 수 있다', async () => {
    enter('/seekers', 'guest');
    await waitFor(() => expect(currentLocation()).toBe('/login?next=%2Fseekers'));
  });

  it('[SEK-02] Given ADMIN, When /seekers 진입, Then 목록이 보이고 [구직 글 쓰기]는 없다', async () => {
    enter('/seekers', 'ADMIN');

    await card(FIRST.title);

    expect(currentLocation()).toBe('/seekers');
    expect(screen.queryByRole('link', { name: '구직 글 쓰기' })).not.toBeInTheDocument();
  });

  it('[SEK-02] Given USER, When /seekers 진입, Then [구직 글 쓰기] 링크가 /seekers/new로 간다', async () => {
    enter('/seekers');

    expect(await screen.findByRole('link', { name: '구직 글 쓰기' })).toHaveAttribute(
      'href',
      '/seekers/new',
    );
  });

  it('[SEK-02] Given 지역과 작업 종류 칩, When 여러 개를 켬, Then 쉼표 목록이 바로 URL에 쓰이고 요청에 같은 값이 간다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers?page=3');
    await card(FIRST.title);

    await toggleOption(user, '지역', '경북');
    await toggleOption(user, '지역', '전남');
    await toggleOption(user, '작업 종류', '수확');

    await waitFor(() =>
      expect(currentLocation()).toBe('/seekers?regionCode=46%2C47&workTypeCode=HARVEST'),
    );
    await waitFor(() => {
      const last = searchRequests(fetchMock).at(-1);
      expect(last?.has('page')).toBe(false);
      expect(last?.get('regionCode')).toBe('46,47');
      expect(last?.get('workTypeCode')).toBe('HARVEST');
    });
  });

  it('[SEK-02] Given 검색어를 치고 [검색]을 누르지 않음, When 지역을 고름, Then 검색어도 함께 조건이 된다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers');
    await card(FIRST.title);

    await user.type(screen.getByRole('searchbox', { name: '검색어' }), '사과');
    await toggleOption(user, '지역', '경북');

    await waitFor(() => expect(searchRequests(fetchMock).at(-1)?.get('regionCode')).toBe('47'));
    expect(searchRequests(fetchMock).at(-1)?.get('keyword')).toBe('사과');
    expect(screen.getByRole('searchbox', { name: '검색어' })).toHaveValue('사과');
  });

  it('[SEK-02] Given 검색어와 음수 희망 일당을 넣음, When 지역을 고름, Then 지역만 조건이 되고 입력과 오류 문구가 남는다', async () => {
    const user = userEvent.setup();
    enter('/seekers');
    await card(FIRST.title);

    await user.type(screen.getByRole('searchbox', { name: '검색어' }), '사과');
    fireEvent.change(screen.getByLabelText('희망 일당(원 이하)'), { target: { value: '-1' } });
    await toggleOption(user, '지역', '경북');

    await waitFor(() => expect(currentLocation()).toBe('/seekers?regionCode=47'));
    expect(screen.getByRole('searchbox', { name: '검색어' })).toHaveValue('사과');
    expect(screen.getByLabelText('희망 일당(원 이하)')).toHaveValue('-1');
    expect(screen.getByText('희망 급여는 0 이상으로 입력해 주세요.')).toBeVisible();
  });

  it('[SEK-02] Given 검색 화면, When 렌더, Then 제목이 작업자 찾기이고 카드에 종류 글자 "구직 글"은 없다', async () => {
    enter('/seekers');

    const first = within(await card(FIRST.title));

    expect(screen.getByRole('heading', { level: 1, name: '작업자 찾기' })).toBeVisible();
    expect(first.queryByText('구직 글')).toBeNull();
  });

  it('[SEK-02] Given 희망 시급 13,000원 이하, When 검색, Then 방식이 요청에 있고 조건에 "희망 시급"이 보이며 지우면 함께 빠진다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers');
    await card(FIRST.title);

    await openConditions(user);
    await user.click(screen.getByRole('radio', { name: '시급' }));
    await user.type(screen.getByLabelText('희망 시급(원 이하)'), '13000');
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() => expect(currentLocation()).toBe('/seekers?wageType=HOURLY&maxWage=13000'));
    await waitFor(() => expect(searchRequests(fetchMock).at(-1)?.get('wageType')).toBe('HOURLY'));
    await user.click(screen.getByRole('button', { name: '희망 시급: 13,000원 이하 조건 지우기' }));

    await waitFor(() => expect(currentLocation()).toBe('/seekers'));
    await waitFor(() => expect(searchRequests(fetchMock).at(-1)?.has('wageType')).toBe(false));
  });

  it('[SEK-02] Given 금액 없이 방식만 있는 주소, When 렌더, Then 방식으로 거르지 않는다', async () => {
    const { fetchMock } = enter('/seekers?wageType=HOURLY');
    await card(FIRST.title);

    expect(searchRequests(fetchMock).at(-1)?.has('wageType')).toBe(false);
    expect(screen.queryByRole('button', { name: /조건 지우기$/ })).not.toBeInTheDocument();
  });

  it('[SEK-02] Given 28, 31일에 자리가 남은 내 공고, When 체크를 켬, Then availableOn에 두 날이 있고 행에 겹친 날짜가 보인다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers', 'USER', openDatesApi());
    await card(FIRST.title);

    const box = await screen.findByRole('checkbox', { name: OPEN_DATES_LABEL });
    expect(box).not.toBeChecked();
    expect(box).toHaveAccessibleDescription(
      '“딸기 하우스” 공고에서 12/28, 12/31에 자리가 남았어요.',
    );
    await user.click(box);

    await waitFor(() =>
      expect(searchRequests(fetchMock).at(-1)?.get('availableOn')).toBe('2099-12-28,2099-12-31'),
    );
    expect(currentLocation()).toBe('/seekers?openDates=true');
    expect(await screen.findByText('12/28, 12/31 가능')).toBeVisible();
    expect(within(await card(FIRST.title)).getByText('12/28, 12/31 가능')).toBeVisible();
  });

  it('[SEK-02] Given 자리가 남은 공고가 없음, When 체크한 주소로 렌더, Then 체크가 없고 날짜로 거르지 않는다', async () => {
    const { fetchMock } = enter('/seekers?openDates=true');
    await card(FIRST.title);

    expect(screen.queryByRole('checkbox', { name: OPEN_DATES_LABEL })).not.toBeInTheDocument();
    expect(requestsOf(fetchMock)).toContain('GET /api/jobs/mine/open-dates');
    expect(searchRequests(fetchMock).every((request) => !request.has('availableOn'))).toBe(true);
  });

  it('[SEK-02] Given 체크한 주소와 자리가 남은 날 조회 실패, When 렌더, Then 거르지 않은 목록 대신 오류와 [다시 시도]가 보인다', async () => {
    const { fetchMock } = enter('/seekers?openDates=true', 'USER', (request) =>
      request.url === '/api/jobs/mine/open-dates'
        ? Promise.resolve(json(400, { code: 'INVALID_STATE', message: '', fieldErrors: [] }))
        : searchApi()(request),
    );

    expect(await screen.findByRole('button', { name: '다시 시도' })).toBeVisible();
    expect(searchRequests(fetchMock)).toEqual([]);
  });

  it('[SEK-02] Given ADMIN, When 체크한 주소로 진입, Then 내 공고의 날짜를 조회하지 않는다', async () => {
    const { fetchMock } = enter('/seekers?openDates=true', 'ADMIN', openDatesApi());
    await card(FIRST.title);

    expect(requestsOf(fetchMock)).not.toContain('GET /api/jobs/mine/open-dates');
    expect(screen.queryByRole('checkbox', { name: OPEN_DATES_LABEL })).not.toBeInTheDocument();
  });

  it('[SEK-02] Given 검색어 입력에 포커스, When Enter로 검색, Then 같은 입력에 포커스가 남는다', async () => {
    const user = userEvent.setup();
    enter('/seekers');
    await card(FIRST.title);
    const box = screen.getByRole('searchbox', { name: '검색어' });

    await user.type(box, '김{Enter}');
    await waitFor(() => expect(currentLocation()).toContain('keyword='));

    expect(screen.getByRole('searchbox', { name: '검색어' })).toBe(box);
    expect(box).toHaveFocus();
  });

  it('[SEK-02] Given 서버가 dateFrom을 INVALID_INPUT으로 거절, When 렌더, Then 날짜 시작 아래에 서버 문구가 보이고 오류 영역과 포커스 이동은 없다', async () => {
    const message = '선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.';
    enter('/seekers?dateFrom=0999-01-01', 'USER', (request) =>
      request.method === 'GET' && hasQuery(request.url, '/api/seeker-posts')
        ? Promise.resolve(
            json(400, {
              code: 'INVALID_INPUT',
              message: '입력값을 확인해 주세요.',
              fieldErrors: [{ field: 'dateFrom', message }],
            }),
          )
        : searchApi()(request),
    );

    const input = await screen.findByLabelText('날짜 시작');

    await waitFor(() => expect(input).toHaveAccessibleDescription(message));
    expect(screen.queryByRole('button', { name: '다시 시도' })).not.toBeInTheDocument();
    expect(input).not.toHaveFocus();
  });

  function pagedApi(
    next: () => Response,
    first: components['schemas']['SeekerPostSummary'][] = [FIRST],
  ): ApiHandler {
    const other = searchApi();
    return (request) => {
      if (!hasQuery(request.url, '/api/seeker-posts')) {
        return other(request);
      }
      return Promise.resolve(
        request.url.includes('cursor=c1')
          ? next()
          : json(200, { content: first, nextCursor: 'c1' }),
      );
    };
  }

  const lastPage = () => json(200, { content: [SECOND], nextCursor: null });

  it('[SEK-02] Given 다음 쪽이 있음, When [더 보기], Then 받은 커서로 요청하고 행이 아래에 붙으며 끝에서는 버튼이 없다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers?regionCode=47', 'USER', pagedApi(lastPage));
    await card(FIRST.title);

    await user.click(screen.getByRole('button', { name: '더 보기' }));

    await card(SECOND.title);
    expect(screen.getByRole('link', { name: FIRST.title })).toBeVisible();
    expect(Object.fromEntries(searchRequests(fetchMock).at(-1) ?? [])).toEqual({
      regionCode: '47',
      cursor: 'c1',
    });
    expect(screen.queryByRole('button', { name: '더 보기' })).not.toBeInTheDocument();
  });

  it('[SEK-02] Given 살핀 범위에 맞는 글이 없고 더 남음, When [더 보기], Then 이어서 찾은 글이 보이고 안내가 사라진다', async () => {
    const notice = /여기까지는 맞는 구직 글이 없어요/;
    const user = userEvent.setup();
    enter('/seekers?keyword=샤인', 'USER', pagedApi(lastPage, []));
    expect(await screen.findByText(notice)).toBeVisible();
    expect(screen.queryByText('조건에 맞는 구직 글이 없어요.')).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '더 보기' }));

    await card(SECOND.title);
    expect(screen.queryByText(notice)).not.toBeInTheDocument();
  });

  it('[SEK-02] Given 끝까지 이어서 찾아도 맞는 글이 없음, When [더 보기], Then 빈 상태를 보인다', async () => {
    const user = userEvent.setup();
    enter(
      '/seekers?keyword=샤인',
      'USER',
      pagedApi(() => json(200, page([])), []),
    );

    await user.click(await screen.findByRole('button', { name: '더 보기' }));

    expect(await screen.findByText('조건에 맞는 구직 글이 없어요.')).toBeVisible();
  });

  it('[SEK-02] Given 다음 쪽 조회가 실패, When [더 보기], Then 보던 행이 남고 다시 누르면 이어서 보인다', async () => {
    const user = userEvent.setup();
    let fails = true;
    enter(
      '/seekers',
      'USER',
      pagedApi(() =>
        fails ? json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }) : lastPage(),
      ),
    );
    await card(FIRST.title);

    await user.click(screen.getByRole('button', { name: '더 보기' }));

    expect(
      await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.', {}, { timeout: 3000 }),
    ).toBeVisible();
    expect(screen.getByRole('link', { name: FIRST.title })).toBeVisible();
    fails = false;
    await user.click(screen.getByRole('button', { name: '더 보기' }));
    await card(SECOND.title);
  });

  it('[SEK-02] Given [더 보기]로 두 쪽을 보고 글에 들어감, When 뒤로 가기, Then 두 쪽의 행과 스크롤 위치가 돌아온다', async () => {
    const user = userEvent.setup();
    const { router } = enter('/seekers', 'USER', pagedApi(lastPage));
    await card(FIRST.title);
    await user.click(screen.getByRole('button', { name: '더 보기' }));
    await card(SECOND.title);
    const main = screen.getByRole('main');
    main.scrollTop = 640;
    fireEvent.scroll(main);

    await user.click(screen.getByRole('link', { name: SECOND.title }));
    await waitFor(() => expect(currentLocation()).toBe('/seekers/2'));
    main.scrollTop = 0;
    await act(() => router.navigate(-1));

    expect(screen.getByRole('link', { name: FIRST.title })).toBeVisible();
    expect(screen.getByRole('link', { name: SECOND.title })).toBeVisible();
    expect(screen.getByRole('main').scrollTop).toBe(640);
  });
});

describe('작업자 찾기 /seekers 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-02] Given 받은 구직 글 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter('/seekers');
    await card(FIRST.title);

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(await card(FIRST.title)).toBeVisible();
  });
});

describe('작업자 찾기 /seekers 코드 조회 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-02] Given 지역 코드 조회가 실패하고 URL에 지역 조건이 있음, When /seekers 진입, Then 목록은 보이고 지역 필터만 끄며 URL 값으로 조회한다', async () => {
    const { fetchMock } = enter(
      '/seekers?regionCode=47',
      'USER',
      withFailingCodes(new Set(['REGION']), searchApi()),
    );

    expect(await card(FIRST.title)).toBeVisible();
    expect(screen.getByText('지역 목록을 불러오지 못해 지금은 고를 수 없어요.')).toBeVisible();
    expect(screen.getByRole('combobox', { name: /^지역/ })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(screen.getByRole('combobox', { name: /^작업 종류/ })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(searchRequests(fetchMock)[0]?.get('regionCode')).toBe('47');
    expect(screen.getByRole('button', { name: '지역 조건 1개 지우기' })).toBeVisible();
  });
});
