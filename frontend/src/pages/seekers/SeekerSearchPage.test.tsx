import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  currentLocation,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
  type Session,
} from '../../testing/session';

const CODES: Record<string, { code: string; codeName: string }[]> = {
  REGION: [
    { code: '46', codeName: '전남' },
    { code: '47', codeName: '경북' },
  ],
  WORK_TYPE: [{ code: 'HARVEST', codeName: '수확' }],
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
};

const SECOND = {
  ...FIRST,
  id: 2,
  title: '아무 일이나 합니다',
  workTypeCode: null,
  workTypeName: null,
  desiredWage: 90000,
  seeker: {
    id: 8,
    name: '이영희',
    gradeCode: 'SPROUT',
    avgRating: null,
    completedCount: 0,
    noShowCount90d: 2,
  },
};

function page(content: unknown[]) {
  return {
    content,
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
  };
}

function searchApi(posts: unknown[] = [FIRST, SECOND]): ApiHandler {
  return ({ method, url }) => {
    const code = /^\/api\/codes\/(\w+)$/.exec(url)?.[1];
    if (method === 'GET' && code !== undefined && code in CODES) {
      return Promise.resolve(json(200, CODES[code]));
    }
    if (method === 'GET' && url.startsWith('/api/seeker-posts?')) {
      return Promise.resolve(json(200, page(posts)));
    }
    return undefined;
  };
}

function enter(path: string, session: Session = 'USER', handle: ApiHandler = searchApi()) {
  return renderAt({ path, session, routes: <AppRoutes />, handle });
}

function searchRequests(fetchMock: Parameters<typeof requestsOf>[0]): URLSearchParams[] {
  return requestsOf(fetchMock)
    .filter((request) => request.startsWith('GET /api/seeker-posts?'))
    .map((request) => new URLSearchParams(request.slice('GET /api/seeker-posts?'.length)));
}

async function card(title: string): Promise<HTMLElement> {
  const link = await screen.findByRole('link', { name: title });
  const item = link.closest('li');
  if (item === null) {
    throw new Error('카드가 목록 항목 안에 없습니다.');
  }
  return item;
}

describe('구직자 찾기 /seekers', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-02] Given 검색 결과 2건, When /seekers 진입, Then 카드에 제목, 지역, 작업 종류, 희망 일당, 날짜 범위, 구직자 이름·등급 배지·평점·완료·노쇼가 보인다', async () => {
    enter('/seekers');

    const first = within(await card(FIRST.title));
    const second = within(await card(SECOND.title));

    expect(first.getByRole('link', { name: FIRST.title })).toHaveAttribute('href', '/seekers/1');
    expect(first.getByText('경북 · 수확')).toBeVisible();
    expect(first.getByText('희망 120,000원')).toBeVisible();
    expect(first.getByText('2099-12-10 ~ 2099-12-20 (6일)')).toBeVisible();
    expect(first.getByText(/김철수/)).toBeVisible();
    expect(first.getByText('우수')).toBeVisible();
    expect(first.getByText(/평점 4\.7/)).toBeVisible();
    expect(first.getByText(/완료 15/)).toBeVisible();
    expect(first.getByText(/노쇼 0/)).toBeVisible();
    expect(second.getByText('경북 · 작업 무관')).toBeVisible();
    expect(second.getByText(/평점 -/)).toBeVisible();
    expect(second.getByText(/노쇼 2/)).toBeVisible();
  });

  it('[SEK-02] Given 필터 변경, When 지역·날짜 시작·날짜 종료·희망 일당을 바꿈, Then URL 키가 바뀌고 page가 0이 되며 같은 조건으로 다시 조회한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers?page=3');
    await card(FIRST.title);

    await user.selectOptions(screen.getByLabelText('지역'), '47');
    fireEvent.change(screen.getByLabelText('날짜 시작'), { target: { value: '2099-12-10' } });
    fireEvent.change(screen.getByLabelText('날짜 종료'), { target: { value: '2099-12-15' } });
    await user.type(screen.getByLabelText('희망 일당'), '100000');
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() => {
      expect(currentLocation()).toBe(
        '/seekers?regionCode=47&dateFrom=2099-12-10&dateTo=2099-12-15&maxWage=100000',
      );
    });
    await waitFor(() => {
      const last = searchRequests(fetchMock).at(-1);
      expect(last?.get('page')).toBe('0');
      expect(last?.get('regionCode')).toBe('47');
      expect(last?.get('dateFrom')).toBe('2099-12-10');
      expect(last?.get('dateTo')).toBe('2099-12-15');
      expect(last?.get('maxWage')).toBe('100000');
      expect(last?.has('date')).toBe(false);
    });
  });

  it('[SEK-02] Given 검색 화면, When 범위 "작성자"를 고르고 검색어를 넣은 뒤 Enter, Then URL에 keyword, searchType=seeker가 쓰이고 page 0으로 같은 값을 요청한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers?page=3');
    await card(FIRST.title);

    await user.selectOptions(screen.getByRole('combobox', { name: '검색 범위' }), '작성자');
    await user.type(screen.getByRole('searchbox', { name: '검색어' }), '김철수{Enter}');

    await waitFor(() => {
      expect(currentLocation()).toBe(
        '/seekers?keyword=%EA%B9%80%EC%B2%A0%EC%88%98&searchType=seeker',
      );
    });
    await waitFor(() => {
      const last = searchRequests(fetchMock).at(-1);
      expect(last?.get('page')).toBe('0');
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

    expect(screen.getByLabelText('날짜 시작')).toHaveValue('2099-12-10');
    expect(screen.getByLabelText('날짜 종료')).toHaveValue('2099-12-15');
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

  it('[SEK-02] Given 희망 일당 입력, When 포커스, Then 보조기술에 "원 이하"가 설명으로 전달된다', async () => {
    enter('/seekers');
    await card(FIRST.title);

    expect(screen.getByLabelText('희망 일당')).toHaveAccessibleDescription('원 이하');
  });

  it('[SEK-02] Given 희망 일당이 음수, When 검색, Then 5절 maxWage 문구가 보이고 URL이 바뀌지 않는다', async () => {
    const user = userEvent.setup();
    enter('/seekers');
    await card(FIRST.title);

    await user.type(screen.getByLabelText('희망 일당'), '-5');
    await user.click(screen.getByRole('button', { name: '검색' }));

    expect(await screen.findByText('희망 일당은 0 이상으로 입력해 주세요.')).toBeVisible();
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
});
