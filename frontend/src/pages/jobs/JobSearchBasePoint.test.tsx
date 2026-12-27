import { pickOption, queryAlert } from './testHelpers';
import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Suspense, use, useState } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { loadKakaoMaps } from '../../lib/kakao';
import { AppRoutes } from '../../routes/AppRoutes';
import { installKakaoFake, type KakaoFake } from '../../testing/kakaoFake';
import {
  hasQuery,
  currentLocation,
  json,
  queryAnyDialog,
  renderAt,
  requestsOf,
  type ApiHandler,
  type Session,
} from '../../testing/session';
import type { components } from '../../api/schema';
import { meQueryKey } from '../../api/queryClient';
import { JobSearchPage } from './JobSearchPage';
import { codeItem } from '../../testing/codes';

vi.mock('../../lib/kakao', () => ({ loadKakaoMaps: vi.fn() }));

const CODES: Record<string, components['schemas']['CodeItem'][]> = {
  REGION: [codeItem('REGION', '47', '경북')],
  CROP: [codeItem('CROP', 'FRUIT', '과수')],
  WORK_TYPE: [codeItem('WORK_TYPE', 'HARVEST', '수확')],
};

const NEAR = {
  id: 101,
  title: '가까운 사과 공고',
  distanceKm: 3.2,
} satisfies Partial<components['schemas']['JobSummary']>;
const PLAIN = {
  id: 102,
  title: '거리 없는 공고',
  distanceKm: null,
} satisfies Partial<components['schemas']['JobSummary']>;

const DENIED = '위치 권한이 없어요. 브라우저 설정에서 허용하거나 지도에서 위치를 골라 주세요.';
const UNAVAILABLE = '현재 위치를 가져오지 못했어요. 지도에서 위치를 골라 주세요.';
const OUTSIDE = '대한민국 밖의 위치로는 찾을 수 없어요. 지도에서 위치를 다시 골라 주세요.';
const MAP_FAILED = '지도를 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요.';

function job(overrides: Pick<components['schemas']['JobSummary'], 'id' | 'title' | 'distanceKm'>) {
  return {
    regionCode: '47',
    regionName: '경북',
    cropCode: 'FRUIT',
    cropName: '과수',
    workTypeCode: 'HARVEST',
    workTypeName: '수확',
    firstWorkDate: '2026-12-10',
    lastWorkDate: '2026-12-10',
    workDayCount: 1,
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
    thumbnailFileId: null,
    createdAt: '2026-12-07T09:40:00+09:00',
    editable: null,
    deletable: null,
    ...overrides,
  } satisfies components['schemas']['JobSummary'];
}

function page<T>(content: readonly T[]) {
  return {
    content: [...content],
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
  };
}

function searchApi(content: components['schemas']['JobSummary'][] = [job(NEAR)]): ApiHandler {
  return ({ method, url }) => {
    const code = /^\/api\/codes\/(\w+)$/.exec(url)?.[1];
    if (method === 'GET' && code !== undefined && code in CODES) {
      return Promise.resolve(json(200, CODES[code]));
    }
    if (method === 'GET' && hasQuery(url, '/api/jobs/date-counts')) {
      return Promise.resolve(json(200, []));
    }
    if (method === 'GET' && hasQuery(url, '/api/jobs')) {
      return Promise.resolve(json(200, page(content)));
    }
    return undefined;
  };
}

function enter(
  path: string,
  content?: components['schemas']['JobSummary'][],
  session: Session = 'USER',
) {
  return renderAt({ path, session, routes: <AppRoutes />, handle: searchApi(content) });
}

async function card(title: string): Promise<HTMLElement> {
  const item = (await screen.findByRole('link', { name: title })).closest('li');
  if (item === null) {
    throw new Error('카드가 목록 항목 안에 없습니다.');
  }
  return item;
}

function searchRequests(fetchMock: Parameters<typeof requestsOf>[0]): Record<string, string>[] {
  return requestsOf(fetchMock)
    .filter((request) => request.startsWith('GET /api/jobs?'))
    .map((request) =>
      Object.fromEntries(new URLSearchParams(request.slice('GET /api/jobs?'.length))),
    );
}

function urlParams(): Record<string, string> {
  const location = currentLocation() ?? '';
  const [, query = ''] = location.split('?');
  return Object.fromEntries(new URLSearchParams(query));
}

type PositionCallback = (position: { coords: { latitude: number; longitude: number } }) => void;
type ErrorCallback = (error: { code: number }) => void;

function stubGeolocation(
  behave: (success: PositionCallback, failure: ErrorCallback) => void,
): void {
  Object.defineProperty(navigator, 'geolocation', {
    configurable: true,
    value: { getCurrentPosition: vi.fn(behave) },
  });
}

let fake: KakaoFake;

beforeEach(() => {
  vi.mocked(loadKakaoMaps).mockReset();
  fake = installKakaoFake();
});

afterEach(() => {
  Reflect.deleteProperty(navigator, 'geolocation');
  vi.unstubAllGlobals();
});

const ANSWERS: [string, (success: PositionCallback, failure: ErrorCallback) => void][] = [
  ['위치가 도착', (success) => success({ coords: { latitude: 37.5, longitude: 127.1 } })],
  ['위치 확인이 실패', (_success, failure) => failure({ code: 2 })],
];

describe('JobSearchPage 기준 위치', () => {
  it('[JOB-08] Given 공고 목록, When [내 위치에서 찾기]를 누르고 위치를 받음, Then URL에 lat·lng가 생기고 page가 1이며 GET /api/jobs에 lat·lng가 들어간다', async () => {
    const user = userEvent.setup();
    stubGeolocation((success) => success({ coords: { latitude: 37.5, longitude: 127.1 } }));
    const { fetchMock } = enter('/jobs?page=3');
    await screen.findByRole('link', { name: NEAR.title });

    await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));

    await waitFor(() => expect(urlParams()).toEqual({ lat: '37.5', lng: '127.1' }));
    await waitFor(() =>
      expect(searchRequests(fetchMock).at(-1)).toEqual({
        lat: '37.5',
        lng: '127.1',
        sort: 'distanceAsc',
      }),
    );
  });

  it('[PRV-02] Given 비로그인과 URL의 기준 위치, When 열기, Then 위치 버튼 대신 로그인 링크가 보이고 요청에 lat·lng와 가까운순이 없다', async () => {
    const { fetchMock } = enter(
      '/jobs?lat=36.5&lng=127.8&radiusKm=5&sort=distanceAsc',
      undefined,
      'guest',
    );
    await screen.findByRole('link', { name: NEAR.title });

    expect(screen.getByRole('link', { name: '로그인하고 가까운 공고 찾기' })).toHaveAttribute(
      'href',
      '/login?next=%2Fjobs%3Flat%3D36.5%26lng%3D127.8%26radiusKm%3D5%26sort%3DdistanceAsc',
    );
    expect(screen.queryByRole('button', { name: '내 위치에서 찾기' })).toBeNull();
    expect(screen.queryByRole('button', { name: '지도에서 위치 고르기' })).toBeNull();
    expect(searchRequests(fetchMock)).toEqual([{}]);
  });

  it('[JOB-08] Given 위치를 받는 중, When 화면을 그림, Then [내 위치에서 찾기]는 비활성이고 이름이 "위치 확인 중"이다', async () => {
    const user = userEvent.setup();
    stubGeolocation(() => undefined);
    enter('/jobs');
    await screen.findByRole('link', { name: NEAR.title });

    await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));

    expect(await screen.findByRole('button', { name: '위치 확인 중' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(screen.queryByRole('button', { name: '내 위치에서 찾기' })).toBeNull();
  });

  it('[JOB-08] Given 위치를 받는 중에 정렬을 바꿈, When 위치가 도착, Then 바꾼 정렬이 남고 lat·lng가 더해진다', async () => {
    const user = userEvent.setup();
    let arrive: PositionCallback = () => undefined;
    stubGeolocation((success) => {
      arrive = success;
    });
    enter('/jobs');
    await screen.findByRole('link', { name: NEAR.title });
    await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));
    await pickOption(user, '정렬', '하루 급여 높은순');
    await waitFor(() => expect(urlParams()).toEqual({ sort: 'wageDesc' }));

    act(() => arrive({ coords: { latitude: 37.5, longitude: 127.1 } }));

    await waitFor(() =>
      expect(urlParams()).toEqual({ sort: 'wageDesc', lat: '37.5', lng: '127.1' }),
    );
  });

  it.each(ANSWERS)(
    '[JOB-08] Given 위치를 받는 중에 다른 화면으로 옮김, When %s, Then 옮긴 화면에 머물고 토스트가 없다',
    async (_name, settle) => {
      const user = userEvent.setup();
      let finish: () => void = () => undefined;
      stubGeolocation((success, failure) => {
        finish = () => settle(success, failure);
      });
      enter('/jobs');
      await screen.findByRole('link', { name: NEAR.title });
      await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));
      await user.click(screen.getByRole('link', { name: NEAR.title }));
      await waitFor(() => expect(currentLocation()).toMatch(/^\/jobs\/101/));
      const moved = currentLocation();

      await act(async () => {
        finish();
        await new Promise((resolve) => setTimeout(resolve, 0));
      });

      expect(currentLocation()).toBe(moved);
      expect(screen.queryByText(UNAVAILABLE)).toBeNull();
    },
  );

  it.each(ANSWERS)(
    '[JOB-08] Given 위치를 받는 중에 로그아웃함, When %s, Then URL에 위치가 없고 토스트가 없다',
    async (_name, settle) => {
      const user = userEvent.setup();
      let finish: () => void = () => undefined;
      stubGeolocation((success, failure) => {
        finish = () => settle(success, failure);
      });
      const { client } = enter('/jobs');
      await screen.findByRole('link', { name: NEAR.title });
      await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));
      act(() => {
        client.setQueryData(meQueryKey, null);
      });
      await screen.findByRole('link', { name: '로그인하고 가까운 공고 찾기' });

      await act(async () => {
        finish();
        await new Promise((resolve) => setTimeout(resolve, 0));
      });

      expect(urlParams()).toEqual({});
      expect(screen.queryByText(UNAVAILABLE)).toBeNull();
    },
  );

  it('[JOB-08] Given 위치를 받는 중에 다음 화면의 파일을 받느라 목록이 숨겨짐, When 목록이 다시 보임, Then 위치를 다시 묻지 않고 늦은 위치를 버린다', async () => {
    const user = userEvent.setup();
    let arrive: PositionCallback = () => undefined;
    const ask = vi.fn((success: PositionCallback) => {
      arrive = success;
    });
    stubGeolocation(ask);
    let hide: (hidden: boolean) => void = () => undefined;
    const never = new Promise<never>(() => undefined);
    function Next() {
      return use(never);
    }
    function Shell() {
      const [hidden, setHidden] = useState(false);
      hide = setHidden;
      return (
        <Suspense fallback={null}>
          <JobSearchPage />
          {hidden && <Next />}
        </Suspense>
      );
    }
    renderAt({ path: '/jobs', session: 'USER', routes: <Shell />, handle: searchApi() });
    await screen.findByRole('link', { name: NEAR.title });
    await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));
    act(() => hide(true));
    act(() => hide(false));

    await act(async () => {
      arrive({ coords: { latitude: 37.5, longitude: 127.1 } });
      await new Promise((resolve) => setTimeout(resolve, 0));
    });

    expect(ask).toHaveBeenCalledTimes(1);
    expect(urlParams()).toEqual({});
    expect(screen.getByRole('button', { name: '내 위치에서 찾기' })).toBeEnabled();
  });

  it('[JOB-08] Given 위치를 받는 중에 지도에서 위치를 고름, When 현재 위치가 도착, Then 지도에서 고른 위치가 남는다', async () => {
    const user = userEvent.setup();
    let arrive: PositionCallback = () => undefined;
    stubGeolocation((success) => {
      arrive = success;
    });
    enter('/jobs');
    await screen.findByRole('link', { name: NEAR.title });
    await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));
    await user.click(screen.getByRole('button', { name: '지도에서 위치 고르기' }));
    const dialog = await screen.findByRole('dialog', { name: '기준 위치 고르기' });
    await waitFor(() => expect(fake.mapCount()).toBe(1));
    fake.clickMap(36.5, 128.5);
    const apply = within(dialog).getByRole('button', { name: '이 위치로 찾기' });
    await waitFor(() => expect(apply).not.toHaveAttribute('aria-disabled', 'true'));
    await user.click(apply);
    await waitFor(() => expect(urlParams()).toEqual({ lat: '36.5', lng: '128.5' }));

    await act(async () => {
      arrive({ coords: { latitude: 37.5, longitude: 127.1 } });
      await new Promise((resolve) => setTimeout(resolve, 0));
    });

    expect(urlParams()).toEqual({ lat: '36.5', lng: '128.5' });
  });

  it('[JOB-08] Given 위치 권한 거부, When [내 위치에서 찾기], Then 토스트가 뜨고 URL과 목록은 그대로다', async () => {
    const user = userEvent.setup();
    stubGeolocation((_success, failure) => failure({ code: 1 }));
    enter('/jobs?sort=wageDesc');
    await screen.findByRole('link', { name: NEAR.title });

    await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));

    expect(await screen.findByText(DENIED)).toBeVisible();
    expect(urlParams()).toEqual({ sort: 'wageDesc' });
    expect(screen.getByRole('link', { name: NEAR.title })).toBeVisible();
    expect(screen.getByRole('button', { name: '내 위치에서 찾기' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it.each([
    ['시간 초과', { code: 3 }],
    ['위치 확인 실패', { code: 2 }],
  ])(
    '[JOB-08] Given 위치를 못 가져오는 그 밖의 실패(%s), When [내 위치에서 찾기], Then 토스트가 뜬다',
    async (_name, error) => {
      const user = userEvent.setup();
      stubGeolocation((_success, failure) => failure(error));
      enter('/jobs');
      await screen.findByRole('link', { name: NEAR.title });

      await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));

      expect(await screen.findByText(UNAVAILABLE)).toBeVisible();
      expect(urlParams()).toEqual({});
    },
  );

  it('[JOB-08] Given 위치를 지원하지 않는 브라우저, When [내 위치에서 찾기], Then 토스트가 뜬다', async () => {
    const user = userEvent.setup();
    enter('/jobs');
    await screen.findByRole('link', { name: NEAR.title });

    await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));

    expect(await screen.findByText(UNAVAILABLE)).toBeVisible();
  });

  it('[JOB-08] Given [지도에서 위치 고르기] 모달, When 열기, Then [이 위치로 찾기]는 비활성이고 지도를 누르면 활성이 된다. 누르면 모달이 닫히고 URL에 lat·lng가 생기며 검색한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/jobs?page=2');
    await screen.findByRole('link', { name: NEAR.title });

    await user.click(screen.getByRole('button', { name: '지도에서 위치 고르기' }));
    const dialog = await screen.findByRole('dialog', { name: '기준 위치 고르기' });
    expect(within(dialog).getByText('지도를 눌러 기준 위치를 정하세요.')).toBeVisible();
    const apply = within(dialog).getByRole('button', { name: '이 위치로 찾기' });
    expect(apply).toHaveAttribute('aria-disabled', 'true');
    await screen.findByTestId('kakao-map');
    await waitFor(() => expect(fake.mapCount()).toBe(1));
    fake.clickMap(37.5123456, 127.1234567);
    await waitFor(() => expect(apply).not.toHaveAttribute('aria-disabled', 'true'));
    await user.click(apply);

    await waitFor(() => expect(queryAnyDialog()).toBeNull());
    expect(urlParams()).toEqual({ lat: '37.512346', lng: '127.123457' });
    await waitFor(() =>
      expect(searchRequests(fetchMock).at(-1)).toEqual({
        lat: '37.512346',
        lng: '127.123457',
        sort: 'distanceAsc',
      }),
    );
  });

  it('[JOB-08] Given 받은 현재 위치가 PRD 6절 범위 밖, When [내 위치에서 찾기], Then 토스트가 뜨고 URL과 목록은 그대로다', async () => {
    const user = userEvent.setup();
    stubGeolocation((success) => success({ coords: { latitude: 48.85, longitude: 2.35 } }));
    const { fetchMock } = enter('/jobs?sort=wageDesc');
    await screen.findByRole('link', { name: NEAR.title });
    const before = searchRequests(fetchMock).length;

    await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));

    expect(await screen.findByText(OUTSIDE)).toBeVisible();
    expect(urlParams()).toEqual({ sort: 'wageDesc' });
    expect(searchRequests(fetchMock)).toHaveLength(before);
    expect(screen.getByRole('link', { name: NEAR.title })).toBeVisible();
  });

  it('[JOB-08] Given 모달에서 PRD 6절 범위 밖의 점을 누름, When [이 위치로 찾기], Then 같은 토스트가 뜨고 모달은 열려 있으며 URL은 그대로다', async () => {
    const user = userEvent.setup();
    enter('/jobs?page=2');
    await screen.findByRole('link', { name: NEAR.title });

    await user.click(screen.getByRole('button', { name: '지도에서 위치 고르기' }));
    const dialog = await screen.findByRole('dialog', { name: '기준 위치 고르기' });
    await waitFor(() => expect(fake.mapCount()).toBe(1));
    fake.clickMap(48.85, 2.35);
    const apply = within(dialog).getByRole('button', { name: '이 위치로 찾기' });
    await waitFor(() => expect(apply).not.toHaveAttribute('aria-disabled', 'true'));
    await user.click(apply);

    expect(await screen.findByText(OUTSIDE)).toBeVisible();
    expect(screen.getByRole('dialog', { name: '기준 위치 고르기' })).toBeVisible();
    expect(urlParams()).toEqual({ page: '2' });
  });

  it('[JOB-08] Given 기준 위치가 URL에 있음, When 모달을 엶, Then 지도 중심과 핀이 그 점이다. 없으면 처음 중심이다', async () => {
    const user = userEvent.setup();
    enter('/jobs?lat=37.5&lng=127.1');
    await screen.findByRole('link', { name: NEAR.title });

    await user.click(screen.getByRole('button', { name: '지도에서 위치 고르기' }));

    const map = await screen.findByTestId('kakao-map');
    await waitFor(() => expect(map).toHaveAttribute('data-center-lat', '37.5'));
    expect(map).toHaveAttribute('data-center-lng', '127.1');
    expect(await screen.findByTestId('kakao-pin')).toHaveAttribute('data-lat', '37.5');
  });

  it('[JOB-08] Given 기준 위치가 없음, When 모달을 엶, Then 지도 중심은 36.5, 127.8이고 핀이 없다', async () => {
    const user = userEvent.setup();
    enter('/jobs');
    await screen.findByRole('link', { name: NEAR.title });

    await user.click(screen.getByRole('button', { name: '지도에서 위치 고르기' }));

    const map = await screen.findByTestId('kakao-map');
    await waitFor(() => expect(map).toHaveAttribute('data-center-lat', '36.5'));
    expect(map).toHaveAttribute('data-center-lng', '127.8');
    expect(screen.queryByTestId('kakao-pin')).toBeNull();
  });

  it('[JOB-08] Given 기준 위치가 있고 반경 선택이 기본, When 반경을 바꿈, Then URL의 radiusKm가 바뀌고 page가 1이며 바로 검색한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/jobs?lat=37.5&lng=127.1&page=2');
    await screen.findByRole('link', { name: NEAR.title });
    const radius = screen.getByRole('combobox', { name: '반경' });
    expect(radius).toHaveTextContent('10km');

    await pickOption(user, '반경', '5km');

    await waitFor(() => expect(urlParams()).toEqual({ lat: '37.5', lng: '127.1', radiusKm: '5' }));
    await waitFor(() =>
      expect(searchRequests(fetchMock).at(-1)).toEqual({
        lat: '37.5',
        lng: '127.1',
        radiusKm: '5',
        sort: 'distanceAsc',
      }),
    );
  });

  it('[JOB-08] Given 기준 위치가 없음, When 화면을 그림, Then 반경 선택이 없다', async () => {
    enter('/jobs');
    await screen.findByRole('link', { name: NEAR.title });

    expect(screen.getByRole('button', { name: '내 위치에서 찾기' })).toBeVisible();
    expect(screen.queryByRole('combobox', { name: '반경' })).toBeNull();
  });

  it('[JOB-08] Given 기준 위치가 URL에 있음, When 화면을 그림, Then 칩 "반경: 10km 이내"가 보이고 [x]는 lat·lng·radiusKm와 sort=distanceAsc를 URL에서 함께 지운다', async () => {
    const user = userEvent.setup();
    enter('/jobs?lat=37.5&lng=127.1&sort=distanceAsc&regionCode=47');
    await screen.findByRole('link', { name: NEAR.title });

    expect(screen.getByText('반경: 10km 이내')).toBeVisible();
    await user.click(screen.getByRole('button', { name: '반경: 10km 이내 조건 지우기' }));

    await waitFor(() => expect(urlParams()).toEqual({ regionCode: '47' }));
    expect(screen.queryByText('반경: 10km 이내')).toBeNull();
  });

  it('[JOB-08] Given 기준 위치가 없음, When 정렬 선택을 엶, Then "가까운순"이 없다. 기준 위치가 생겨도 정렬은 그대로이고 "가까운순"이 선택지에 생긴다. 고르면 URL sort=distanceAsc다', async () => {
    const user = userEvent.setup();
    stubGeolocation((success) => success({ coords: { latitude: 37.5, longitude: 127.1 } }));
    enter('/jobs?sort=wageDesc');
    await screen.findByRole('link', { name: NEAR.title });
    const sort = screen.getByRole('combobox', { name: '정렬' });
    await user.click(sort);
    expect(
      within(screen.getByRole('listbox', { name: '정렬' })).queryByRole('option', {
        name: '가까운순',
      }),
    ).toBeNull();
    await user.click(sort);

    await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));

    await user.click(sort);
    await waitFor(() =>
      expect(
        within(screen.getByRole('listbox', { name: '정렬' })).getByRole('option', {
          name: '가까운순',
        }),
      ).toBeVisible(),
    );
    expect(sort).toHaveTextContent('하루 급여 높은순');
    await user.click(screen.getByRole('option', { name: '가까운순' }));
    await waitFor(() => expect(urlParams()).toMatchObject({ sort: 'distanceAsc' }));
  });

  it('[JOB-08] Given URL에 sort=distanceAsc만 있고 기준 위치가 없음, When 열기, Then sort를 무시하고 최신순으로 검색한다', async () => {
    const { fetchMock } = enter('/jobs?sort=distanceAsc');
    await screen.findByRole('link', { name: NEAR.title });

    expect(searchRequests(fetchMock)).toEqual([{}]);
    expect(screen.getByRole('combobox', { name: '정렬' })).toHaveTextContent('최신순');
  });

  it.each([
    ['lat만 있음', '/jobs?lat=37.5&radiusKm=5&sort=distanceAsc'],
    ['범위 밖 lat', '/jobs?lat=40&lng=127.1&radiusKm=5'],
    ['범위 밖 lng', '/jobs?lat=37.5&lng=133&radiusKm=5'],
    ['숫자가 아닌 lat', '/jobs?lat=abc&lng=127.1'],
  ])(
    '[JOB-08] Given URL에 %s, When 열기, Then 위치 조건은 모두 무시하고 오류를 보이지 않는다',
    async (_name, path) => {
      const { fetchMock } = enter(path);
      await screen.findByRole('link', { name: NEAR.title });

      expect(searchRequests(fetchMock)).toEqual([{}]);
      expect(screen.queryByText(/반경:/)).toBeNull();
      expect(queryAlert()).toBeNull();
    },
  );

  it('[JOB-08] Given URL에 목록 밖 radiusKm만 있음, When 열기, Then 그 값을 무시하고 GET /api/jobs에 radiusKm를 넣지 않는다', async () => {
    const { fetchMock } = enter('/jobs?lat=37.5&lng=127.1&radiusKm=7');
    await screen.findByRole('link', { name: NEAR.title });

    expect(searchRequests(fetchMock)).toEqual([{ lat: '37.5', lng: '127.1', sort: 'distanceAsc' }]);
    expect(screen.getByText('반경: 10km 이내')).toBeVisible();
  });

  it('[JOB-08] Given 기준 위치 검색 결과에 distanceKm 3.2인 카드와 null인 카드, When 목록을 그림, Then 앞 카드에만 "3.2km"가 보인다', async () => {
    enter('/jobs?lat=37.5&lng=127.1', [job(NEAR), job(PLAIN)]);

    const near = within(await card(NEAR.title));
    const plain = within(await card(PLAIN.title));

    expect(near.getByText('3.2km')).toBeVisible();
    expect(plain.queryByText(/\dkm/)).toBeNull();
  });

  it('[JOB-03] Given 반경 검색 결과가 0건, When 목록을 그림, Then 빈 상태와 [초기화] 링크가 보이고 [초기화]는 기준 위치도 지운다', async () => {
    const user = userEvent.setup();
    enter('/jobs?lat=37.5&lng=127.1&radiusKm=5', []);

    expect(await screen.findByText('조건에 맞는 공고가 없어요.')).toBeVisible();
    await user.click(screen.getByRole('link', { name: '초기화' }));

    await waitFor(() => expect(urlParams()).toEqual({}));
    expect(screen.queryByText(/반경:/)).toBeNull();
  });

  it('[JOB-08] Given SDK 로드 실패, When [지도에서 위치 고르기]를 엶, Then 모달 안에 오류와 [다시 시도]가 보이고 [내 위치에서 찾기]와 반경 없는 검색은 그대로 된다', async () => {
    const user = userEvent.setup();
    vi.mocked(loadKakaoMaps).mockReset();
    vi.mocked(loadKakaoMaps).mockRejectedValue(new Error('load failed'));
    stubGeolocation((success) => success({ coords: { latitude: 37.5, longitude: 127.1 } }));
    enter('/jobs');
    await screen.findByRole('link', { name: NEAR.title });

    await user.click(screen.getByRole('button', { name: '지도에서 위치 고르기' }));
    const dialog = await screen.findByRole('dialog', { name: '기준 위치 고르기' });

    expect(await within(dialog).findByText(MAP_FAILED)).toBeVisible();
    expect(within(dialog).getByRole('button', { name: '다시 시도' })).toBeVisible();
    await user.click(within(dialog).getByRole('button', { name: '닫기' }));
    await user.click(screen.getByRole('button', { name: '내 위치에서 찾기' }));
    await waitFor(() => expect(urlParams()).toEqual({ lat: '37.5', lng: '127.1' }));
  });
});
