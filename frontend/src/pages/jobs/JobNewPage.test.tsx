import { act, cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent, { type UserEvent } from '@testing-library/user-event';
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { meQueryKey } from '../../api/queryClient';
import { loadKakaoMaps } from '../../lib/kakao';
import { AppRoutes } from '../../routes/AppRoutes';
import { addressResult, installKakaoFake, type KakaoFake } from '../../testing/kakaoFake';
import {
  type ResponseBody,
  currentLocation,
  expireSession,
  json,
  memberOf,
  renderAt,
  requestsOf,
  urlOf,
  type ApiHandler,
} from '../../testing/session';
import { dateButton, removeButton } from '../../testing/calendar';
import { pickOption, queryAlert } from './testHelpers';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';
import type { FieldError } from '../../api/apiError';
import { codeItem } from '../../testing/codes';
import { jobDetailOf, jobFileOf } from '../../testing/fixtures';

vi.mock('../../lib/kakao', () => ({ loadKakaoMaps: vi.fn() }));

const LOCATION_REQUIRED = '주소를 검색하거나 지도를 눌러 작업 장소를 정하세요.';
const NO_RESULT =
  '검색 결과가 없어요. 다른 주소나 장소 이름으로 찾거나 지도를 눌러 위치를 정하세요.';
const SEARCH_FAILED =
  '주소를 검색하지 못했어요. 잠시 뒤 다시 시도하거나 지도를 눌러 위치를 정하세요.';
const FOUND = addressResult('경북 안동시 임동면 사과로 12', 128.725678, 36.56789);

let fake: KakaoFake;

beforeEach(() => {
  vi.mocked(loadKakaoMaps).mockReset();
  fake = installKakaoFake();
  fake.addressResults = [FOUND];
});

const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';
const PHOTO_FAILED_TOAST = '사진 1장을 올리지 못했어요. 수정 화면에서 다시 올려 주세요.';

const CODES: Record<string, components['schemas']['CodeItem'][]> = {
  '/api/codes/REGION': [codeItem('REGION', '47', '경북')],
  '/api/codes/CROP': [codeItem('CROP', 'FRUIT', '과수')],
  '/api/codes/WORK_TYPE': [codeItem('WORK_TYPE', 'HARVEST', '수확')],
};

const CREATED = {
  ...jobDetailOf(),
  id: 101,
  title: '사과 수확 일손 구합니다',
  regionCode: '47',
  regionName: '경북',
  cropCode: 'FRUIT',
  cropName: '과수',
  workTypeCode: 'HARVEST',
  workTypeName: '수확',
  firstWorkDate: '2026-12-15',
  lastWorkDate: '2026-12-17',
  workDayCount: 2,
  dailyWage: 120000,
  headcount: 3,
  remainingHeadcount: 3,
  status: 'OPEN',
  posterId: 1,
  posterName: '김농부',
  posterGradeCode: 'SPROUT',
  posterAvgRating: null,
  thumbnailFileId: null,
  createdAt: '2026-12-12T12:00:00+09:00',
  editable: null,
  deletable: null,
  address: '경북 안동시 임동면 사과로 12',
  startTime: '08:00',
  description: '점심 제공',
  workDates: ['2026-12-15', '2026-12-17'],
  files: [],
  poster: { id: 1, name: '김농부', gradeCode: 'SPROUT', avgRating: null, completedCount: 0 },
  hiddenReason: null,
  cancelReason: null,
  myApplication: null,
  hasActiveApplications: false,
} satisfies components['schemas']['JobDetail'];

type Answer = () => Response | Promise<Response>;

const ok =
  (status: number, body: ResponseBody): Answer =>
  () =>
    json(status, body);

function failure(status: number, code: ErrorCode, fieldErrors: readonly FieldError[] = []): Answer {
  return ok(status, { code, message: '', fieldErrors });
}

function newJobApi({
  create = ok(201, CREATED),
  uploads = [],
}: { create?: Answer; uploads?: Answer[] } = {}): ApiHandler {
  let uploadIndex = 0;
  return ({ method, url }) => {
    const codes = CODES[url];
    if (method === 'GET' && codes !== undefined) {
      return Promise.resolve(json(200, codes));
    }
    if (method === 'POST' && url === '/api/jobs') {
      return Promise.resolve(create());
    }
    if (method === 'POST' && url === '/api/jobs/101/files') {
      const answer = uploads[uploadIndex] ?? ok(201, jobFileOf(900 + uploadIndex));
      uploadIndex += 1;
      return Promise.resolve(answer());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler = newJobApi()) {
  return renderAt({ path: '/jobs/new', session: 'USER', routes: <AppRoutes />, handle });
}

function setupUser(): UserEvent {
  return userEvent.setup({ applyAccept: false });
}

async function loaded(): Promise<void> {
  await screen.findByRole('combobox', { name: '지역' });
  await screen.findByRole('combobox', { name: '품목' });
  await screen.findByRole('combobox', { name: '작업 종류' });
}

async function searchAndPick(user: UserEvent, query = '안동 사과로'): Promise<void> {
  await pasteInto(user, screen.getByLabelText('주소 검색'), query);
  await user.click(screen.getByRole('button', { name: '검색' }));
  const results = await screen.findByRole('list', { name: '검색 결과' });
  await user.click(within(results).getByRole('button'));
}

function pin(): HTMLElement {
  return screen.getByTestId('kakao-pin');
}

function locationGroup(): HTMLElement {
  return screen.getByRole('group', { name: '작업 장소 위치' });
}

async function fillAllButDates(user: UserEvent): Promise<void> {
  await fillWithoutLocation(user);
  await searchAndPick(user);
}

async function pasteInto(user: UserEvent, input: HTMLElement, text: string): Promise<void> {
  await user.click(input);
  await user.paste(text);
}

async function fillWithoutLocation(user: UserEvent): Promise<void> {
  await pasteInto(user, screen.getByLabelText('제목'), CREATED.title);
  await pickOption(user, '지역', '경북');
  await pickOption(user, '품목', '과수');
  await pickOption(user, '작업 종류', '수확');
  await pasteInto(user, screen.getByLabelText('주소'), CREATED.address);
  await user.type(screen.getByLabelText('시작 시간'), '08:00');
  await user.type(screen.getByLabelText('끝나는 시간'), '17:00');
  await pasteInto(user, screen.getByLabelText('날짜별 모집 인원(명)'), '3');
  await pasteInto(user, screen.getByLabelText('일당(원)'), '120000');
  await pasteInto(user, screen.getByLabelText(/^설명(\(선택\))?$/), '점심 제공');
}

async function fillAll(user: UserEvent): Promise<void> {
  await fillAllButDates(user);
  await user.click(dateButton('2026-12-15'));
  await user.click(dateButton('2026-12-17'));
}

function photo(name: string, size = 10): File {
  const file = new File([new Uint8Array(10)], name, { type: 'image/jpeg' });
  Object.defineProperty(file, 'size', { value: size });
  return file;
}

function createBodies(fetchMock: ReturnType<typeof enter>['fetchMock']): unknown[] {
  return fetchMock.mock.calls
    .filter(([input, init]) => urlOf(input) === '/api/jobs' && init?.method === 'POST')
    .map(([, init]): unknown =>
      typeof init?.body === 'string' ? JSON.parse(init.body) : undefined,
    );
}

function createKeys(fetchMock: ReturnType<typeof enter>['fetchMock']): (string | null)[] {
  return fetchMock.mock.calls
    .filter(([input, init]) => urlOf(input) === '/api/jobs' && init?.method === 'POST')
    .map(([, init]) => new Headers(init?.headers).get('Idempotency-Key'));
}

function uploadedNames(fetchMock: ReturnType<typeof enter>['fetchMock']): string[] {
  return fetchMock.mock.calls
    .filter(([input]) => urlOf(input) === '/api/jobs/101/files')
    .map(([, init]) => {
      const body = init?.body;
      const file = body instanceof FormData ? body.get('file') : null;
      return file instanceof File ? file.name : '';
    });
}

function fileItem(name: string): HTMLElement {
  const remove = screen.getByRole('button', { name: `${name} 삭제` });
  const item = remove.closest('li');
  if (item === null) {
    throw new Error(`${name} 항목이 없습니다.`);
  }
  return item;
}

function calendar(): HTMLElement {
  return screen.getByRole('group', { name: '작업일' });
}

const RESTORED = '로그아웃되기 전에 쓰던 내용을 불러왔어요. 사진을 골랐다면 다시 골라 주세요.';

function meApi(memberId: () => number, name = () => '김농부'): ApiHandler {
  const base = newJobApi();
  return (request) =>
    request.url === '/api/members/me'
      ? Promise.resolve(json(200, { ...memberOf('USER'), id: memberId(), name: name() }))
      : base(request);
}

async function loginAs(user: UserEvent, memberId: number, handle: ApiHandler = newJobApi()) {
  const page = renderAt({
    path: '/login?next=%2Fjobs%2Fnew&expired=1',
    session: 'guest',
    routes: <AppRoutes />,
    handle: (request) =>
      request.url === '/api/auth/login'
        ? Promise.resolve(json(200, { ...memberOf('USER'), id: memberId }))
        : handle(request),
  });
  await pasteInto(user, await screen.findByLabelText('이메일'), 'farmer@example.com');
  await pasteInto(user, screen.getByLabelText('비밀번호'), 'Password1234');
  await user.click(
    within(screen.getByRole('form', { name: '로그인' })).getByRole('button', { name: '로그인' }),
  );
  await screen.findByRole('heading', { level: 1, name: '공고 등록' });
  await loaded();
  return page;
}

describe('공고 등록 /jobs/new 세션 만료', () => {
  beforeAll(async () => {
    installKakaoFake();
    enter();
    await loaded();
    cleanup();
    renderAt({ path: '/login', session: 'guest', routes: <AppRoutes /> });
    await screen.findByLabelText('이메일');
    cleanup();
  });

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    sessionStorage.clear();
  });

  it('[JOB-01] Given 응답을 받지 못한 등록 뒤 폼을 채운 채 401, When 같은 회원이 다시 로그인하고 [등록], Then 입력과 안내가 보이고 같은 본문과 요청 키로 보내며 보관한 값은 남지 않는다', async () => {
    const user = setupUser();
    const first = enter(newJobApi({ create: () => Promise.reject(new TypeError('끊김')) }));
    await loaded();
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));
    await waitFor(() => expect(createKeys(first.fetchMock)).toHaveLength(1));
    const [body] = createBodies(first.fetchMock);
    const [key] = createKeys(first.fetchMock);
    await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.');
    await expireSession(first);

    const { fetchMock } = await loginAs(user, 1);

    expect(screen.getByLabelText('제목')).toHaveValue(CREATED.title);
    expect(screen.getByText(RESTORED)).toBeVisible();
    expect(sessionStorage).toHaveLength(0);
    await user.click(screen.getByRole('button', { name: '등록' }));
    await waitFor(() => expect(createBodies(fetchMock)).toEqual([body]));
    expect(createKeys(fetchMock)).toEqual([key]);
  });

  it('[JOB-01] Given 공고를 쓰다 401, When 다른 회원이 로그인, Then 앞 사람의 입력과 안내가 보이지 않고 저장소에서도 지워진다', async () => {
    const user = setupUser();
    const first = enter();
    await loaded();
    await fillWithoutLocation(user);
    await expireSession(first);
    expect(JSON.stringify(sessionStorage)).toContain(CREATED.title);

    await loginAs(user, 2);

    expect(screen.getByLabelText('제목')).toHaveValue('');
    expect(screen.getByLabelText('주소')).toHaveValue('');
    expect(screen.queryByText(RESTORED)).not.toBeInTheDocument();
    expect(sessionStorage).toHaveLength(0);
  });

  it('[JOB-01] Given 공고를 쓰는 중, When 다른 탭에서 다른 회원으로 로그인해 me가 바뀜, Then 앞 사람의 입력이 화면에 없다', async () => {
    const user = setupUser();
    let memberId = 1;
    const { client } = enter(meApi(() => memberId));
    await loaded();
    await pasteInto(user, screen.getByLabelText('제목'), CREATED.title);

    memberId = 2;
    await act(() => client.invalidateQueries({ queryKey: meQueryKey }));

    await waitFor(() => expect(screen.getByLabelText('제목')).toHaveValue(''));
  });

  it('[JOB-01] Given 공고를 쓰는 중, When 같은 회원의 me를 다시 받음, Then 쓰던 입력이 그대로다', async () => {
    const user = setupUser();
    let name = '김농부';
    const { client } = enter(
      meApi(
        () => 1,
        () => name,
      ),
    );
    await loaded();
    await pasteInto(user, screen.getByLabelText('제목'), CREATED.title);

    name = '김농장';
    await act(() => client.invalidateQueries({ queryKey: meQueryKey }));

    expect(await screen.findByRole('button', { name: /김농장/ })).toBeInTheDocument();
    expect(screen.getByLabelText('제목')).toHaveValue(CREATED.title);
  });

  it.each([
    ['30분이 되기 직전', 30 * 60_000 - 1, CREATED.title],
    ['30분이 지난 뒤', 30 * 60_000, ''],
  ])(
    '[JOB-01] Given 공고를 쓰다 401, When 같은 회원이 %s 폼을 엶, Then 제목이 그에 맞다',
    async (_when, elapsed, title) => {
      const user = setupUser();
      const first = enter();
      await loaded();
      await pasteInto(user, screen.getByLabelText('제목'), CREATED.title);
      await expireSession(first);

      vi.setSystemTime(Date.now() + elapsed);
      enter();
      await loaded();

      expect(screen.getByLabelText('제목')).toHaveValue(title);
      expect(sessionStorage).toHaveLength(0);
    },
  );

  it('[JOB-01] Given 아무것도 쓰지 않은 등록 화면, When 401, Then 저장소에 넣지 않는다', async () => {
    const first = enter();
    await loaded();

    await expireSession(first);

    expect(sessionStorage).toHaveLength(0);
  });
});

describe('공고 등록 /jobs/new', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[JOB-01] Given 등록 화면, When 그림, Then 입력 라벨이 "날짜별 모집 인원(명)"이고 검증 문구는 그대로다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    const input = screen.getByLabelText('날짜별 모집 인원(명)');
    await user.click(screen.getByRole('button', { name: '등록' }));

    expect(input).toHaveAccessibleDescription(REQUIRED);
  });

  it('[JOB-01] Given 등록 화면, When 4.6 입력을 모두 채우고 [등록], Then POST /api/jobs 본문에 4.6 입력 필드가 있고 workDates는 선택한 날짜 배열이다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(createBodies(fetchMock)).toHaveLength(1));
    expect(createBodies(fetchMock)[0]).toEqual({
      title: CREATED.title,
      regionCode: '47',
      cropCode: 'FRUIT',
      workTypeCode: 'HARVEST',
      address: CREATED.address,
      latitude: 36.56789,
      longitude: 128.725678,
      workDates: ['2026-12-15', '2026-12-17'],
      startTime: '08:00',
      endTime: '17:00',
      restMinutes: 0,
      headcount: 3,
      dailyWage: 120000,
      description: '점심 제공',
    });
  });

  it('[JOB-01] Given 공고 등록 폼, When 렌더, Then "품목" 선택과 "세부 작업" 입력, 안내 문구, 글자 수 0/30이 보인다', async () => {
    enter();
    await loaded();

    const input = screen.getByLabelText(/^세부 작업(\(선택\))?$/);
    expect(input).toBeVisible();
    expect(input).toHaveAccessibleDescription('예: 사과 수확, 소 백신접종, 드론 방제');
    expect(screen.getByText('0/30')).toBeVisible();
  });

  it('[JOB-01] Given 세부 작업에 상한보다 1자 긴 글, When 포커스가 빠짐, Then 오류 문구가 보이고 [등록]해도 요청을 보내지 않는다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    await fillAll(user);

    const input = screen.getByLabelText(/^세부 작업(\(선택\))?$/);
    await pasteInto(user, input, '가'.repeat(31));
    await user.tab();

    expect(input).toHaveAccessibleDescription('세부 작업은 30자 이하로 입력하세요.');
    await user.click(screen.getByRole('button', { name: '등록' }));
    expect(createBodies(fetchMock)).toHaveLength(0);
  });

  it('[JOB-01] Given 세부 작업을 적은 폼과 비운 폼, When [등록], Then 본문에 각각 workDetail이 있고 없다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    await fillAll(user);
    await user.type(screen.getByLabelText(/^세부 작업(\(선택\))?$/), '  사과 수확 ');
    await user.click(screen.getByRole('button', { name: '등록' }));
    await waitFor(() => expect(createBodies(fetchMock)).toHaveLength(1));
    expect(createBodies(fetchMock)[0]).toMatchObject({ workDetail: '사과 수확' });
  });

  it('[JOB-01] Given 세부 작업을 비운 폼, When [등록], Then 본문에 workDetail이 없다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));
    await waitFor(() => expect(createBodies(fetchMock)).toHaveLength(1));
    expect(createBodies(fetchMock)[0]).not.toHaveProperty('workDetail');
  });

  it('[JOB-01] Given 서버가 400(field workDetail)을 돌려줌, When 등록, Then 세부 작업 입력 아래에 서버 메시지가 보인다', async () => {
    const user = setupUser();
    enter(
      newJobApi({
        create: failure(400, 'INVALID_INPUT', [
          { field: 'workDetail', message: '세부 작업은 30자 이하로 입력하세요.' },
        ]),
      }),
    );
    await loaded();
    await fillAll(user);
    await user.type(screen.getByLabelText(/^세부 작업(\(선택\))?$/), '소 백신접종');
    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() =>
      expect(screen.getByLabelText(/^세부 작업(\(선택\))?$/)).toHaveAccessibleDescription(
        '세부 작업은 30자 이하로 입력하세요.',
      ),
    );
  });

  it('[JOB-01] Given 공고 등록 폼, When 주소 검색어를 넣고 [검색]해 결과를 고름, Then 핀과 좌표가 그 점이고 address 입력이 비어 있었다면 그 주소로 채워진다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await searchAndPick(user);

    expect(pin()).toHaveAttribute('data-lat', '36.56789');
    expect(pin()).toHaveAttribute('data-lng', '128.725678');
    expect(screen.getByLabelText('주소')).toHaveValue('경북 안동시 임동면 사과로 12');
    expect(fake.addressQueries).toEqual(['안동 사과로']);
  });

  it('[JOB-01] Given 전국이 보이는 지도, When 검색 결과를 고름, Then 확대한 뒤에 중심을 맞추고 결과 목록이 닫히며 포커스는 위치 묶음에 있다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await searchAndPick(user);

    const map = screen.getByTestId('kakao-map');
    await waitFor(() => expect(map).toHaveAttribute('data-center-lat', '36.56789'));
    expect(map).toHaveAttribute('data-center-set-at-level', '4');
    expect(screen.queryByRole('list', { name: '검색 결과' })).toBeNull();
    expect(locationGroup()).toHaveFocus();
  });

  it('[JOB-01] Given 다시 누른 검색의 응답이 늦음, When 보이던 결과를 고른 뒤 늦은 응답이 옴, Then 결과 목록이 다시 열리지 않는다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    await waitFor(() => expect(fake.mapCount()).toBe(1));
    await pasteInto(user, screen.getByLabelText('주소 검색'), '안동 사과로');
    await user.click(screen.getByRole('button', { name: '검색' }));
    const results = await screen.findByRole('list', { name: '검색 결과' });
    let arrive = (): void => undefined;
    vi.mocked(loadKakaoMaps).mockReturnValueOnce(
      new Promise((resolve) => {
        arrive = () => resolve(fake.kakao);
      }),
    );
    await user.click(screen.getByRole('button', { name: '검색' }));

    await user.click(within(results).getByRole('button'));
    arrive();

    await waitFor(() => expect(fake.addressQueries).toHaveLength(2));
    expect(screen.queryByRole('list', { name: '검색 결과' })).toBeNull();
  });

  it('[JOB-01] Given address에 이미 글을 쓴 폼, When 검색 결과를 고름, Then address는 그대로이고 좌표만 바뀐다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    await user.type(screen.getByLabelText('주소'), '내가 쓴 주소');

    await searchAndPick(user);

    expect(screen.getByLabelText('주소')).toHaveValue('내가 쓴 주소');
    expect(pin()).toHaveAttribute('data-lat', '36.56789');
  });

  it('[JOB-01] Given 주소 검색 결과가 없는 검색어, When [검색], Then 장소 이름 검색을 한 번 더 부르고 둘 다 없으면 안내 문구가 보인다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    fake.addressResults = [];

    await user.type(screen.getByLabelText('주소 검색'), '없는 곳');
    await user.click(screen.getByRole('button', { name: '검색' }));

    expect(await screen.findByText(NO_RESULT)).toBeVisible();
    expect(fake.addressQueries).toEqual(['없는 곳']);
    expect(fake.placeQueries).toEqual(['없는 곳']);
  });

  it('[JOB-01] Given 먼저 누른 검색의 응답이 늦음, When 다른 주소로 다시 [검색]한 뒤 늦은 응답이 옴, Then 마지막 검색의 결과만 보인다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    await waitFor(() => expect(fake.mapCount()).toBe(1));
    let arrive = (): void => undefined;
    vi.mocked(loadKakaoMaps).mockReturnValueOnce(
      new Promise((resolve) => {
        arrive = () => resolve(fake.kakao);
      }),
    );

    await pasteInto(user, screen.getByLabelText('주소 검색'), '먼저 찾은 곳');
    await user.click(screen.getByRole('button', { name: '검색' }));
    await user.clear(screen.getByLabelText('주소 검색'));
    await pasteInto(user, screen.getByLabelText('주소 검색'), '안동 사과로');
    await user.click(screen.getByRole('button', { name: '검색' }));
    expect(await screen.findByRole('button', { name: FOUND.address_name })).toBeVisible();

    fake.addressResults = [addressResult('강원 춘천시 늦은길 1', 127.7, 37.8)];
    await act(async () => {
      arrive();
      await Promise.resolve();
    });

    expect(fake.addressQueries).toEqual(['안동 사과로', '먼저 찾은 곳']);
    expect(screen.getByRole('button', { name: FOUND.address_name })).toBeVisible();
    expect(screen.queryByRole('button', { name: '강원 춘천시 늦은길 1' })).not.toBeInTheDocument();
  });

  it.each<[string, () => void, string[]]>([
    [
      'SDK 로드 실패',
      () => {
        vi.mocked(loadKakaoMaps).mockRejectedValueOnce(new Error('sdk'));
      },
      [],
    ],
    [
      'addressSearch의 ERROR',
      () => {
        fake.addressResults = [];
        fake.addressError = true;
      },
      [],
    ],
    [
      'keywordSearch의 ERROR',
      () => {
        fake.addressResults = [];
        fake.placeError = true;
      },
      ['안동 사과로'],
    ],
  ])(
    '[JOB-01] Given 주소 검색 중 %s, When [검색], Then 검색 실패 문구가 보이고 결과 없음 문구는 보이지 않는다',
    async (_name, breakSearch, placeQueries) => {
      const user = setupUser();
      enter();
      await loaded();
      await waitFor(() => expect(fake.mapCount()).toBe(1));
      breakSearch();

      await user.type(screen.getByLabelText('주소 검색'), '안동 사과로');
      await user.click(screen.getByRole('button', { name: '검색' }));

      expect(await screen.findByText(SEARCH_FAILED)).toBeVisible();
      expect(screen.queryByText(NO_RESULT)).toBeNull();
      expect(fake.placeQueries).toEqual(placeQueries);
    },
  );

  it('[JOB-01] Given 주소 검색 결과가 없고 장소 이름 결과가 있음, When [검색], Then 장소 결과를 골라 위치를 정한다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    fake.addressResults = [];
    fake.placeResults = [
      {
        place_name: '임동 사과농원',
        address_name: '경북 안동시 임동면 1',
        road_address_name: '',
        x: '128.7',
        y: '36.5',
      },
    ];

    await user.type(screen.getByLabelText('주소 검색'), '사과농원');
    await user.click(screen.getByRole('button', { name: '검색' }));
    await user.click(await screen.findByRole('button', { name: /임동 사과농원/ }));

    expect(pin()).toHaveAttribute('data-lat', '36.5');
    expect(screen.getByLabelText('주소')).toHaveValue('경북 안동시 임동면 1');
  });

  it('[JOB-01] Given 핀이 정해진 폼, When 지도를 누르거나 핀을 끎, Then 좌표만 바뀌고 address 입력은 그대로다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    await searchAndPick(user);

    act(() => fake.clickMap(35.1234567, 127.5));
    expect(pin()).toHaveAttribute('data-lat', '35.123457');
    expect(pin()).toHaveAttribute('data-lng', '127.5');
    act(() => fake.dragPin(34.5, 126.25));

    expect(screen.getByLabelText('주소')).toHaveValue('경북 안동시 임동면 사과로 12');
    expect(pin()).toHaveAttribute('data-lat', '34.5');
    expect(pin()).toHaveAttribute('data-lng', '126.25');
  });

  it('[JOB-01] Given 핀을 정하지 않은 폼, When [등록], Then 위치 묶음 아래에 위치 필수 문구가 보이고 요청을 보내지 않는다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    await fillWithoutLocation(user);
    await user.click(dateButton('2026-12-15'));

    await user.click(screen.getByRole('button', { name: '등록' }));

    expect(locationGroup()).toHaveAccessibleDescription(LOCATION_REQUIRED);
    expect(createBodies(fetchMock)).toHaveLength(0);
  });

  it('[JOB-01] Given 서버가 400(field latitude)을 돌려줌, When 등록, Then 위치 묶음 아래에 서버 메시지가 보인다', async () => {
    const user = setupUser();
    enter(
      newJobApi({
        create: failure(400, 'INVALID_INPUT', [
          { field: 'latitude', message: '위도는 33.0~38.7 사이로 입력하세요.' },
        ]),
      }),
    );
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() =>
      expect(locationGroup()).toHaveAccessibleDescription('위도는 33.0~38.7 사이로 입력하세요.'),
    );
  });

  it('[JOB-01] Given 올바르게 입력하고 사진 없음, When [등록], Then 토스트 "공고를 올렸어요"가 뜨고 /my/jobs로 이동한다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    expect(await screen.findByText('공고를 올렸어요')).toBeVisible();
    expect(currentLocation()).toBe('/my/jobs');
  });

  it('[JOB-01] Given 필수 입력이 비어 있음, When [등록], Then 요청하지 않고 필드 아래 필수 문구가 보이고 첫 오류 필드에 포커스가 간다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await user.click(screen.getByRole('button', { name: '등록' }));

    for (const label of [
      '제목',
      '지역',
      '품목',
      '작업 종류',
      '주소',
      '시작 시간',
      '끝나는 시간',
      '날짜별 모집 인원(명)',
      '일당(원)',
    ]) {
      expect(
        screen.getByLabelText(label, { selector: 'input, [role="combobox"]' }),
      ).toHaveAccessibleDescription(REQUIRED);
    }
    expect(screen.getByLabelText('제목')).toHaveFocus();
    expect(locationGroup()).toHaveAccessibleDescription(LOCATION_REQUIRED);
    expect(createBodies(fetchMock)).toHaveLength(0);
  });

  it('[JOB-01] (E-08) Given 작업일 0개, When [등록], Then 달력 아래 "작업일을 1일 이상 고르세요."다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await fillAllButDates(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    expect(calendar()).toHaveAccessibleDescription('작업일을 1일 이상 고르세요.');
    expect(createBodies(fetchMock)).toHaveLength(0);
  });

  it('[JOB-01] (E-08) Given 작업일만 비어 있음, When [등록], Then 달력 묶음에 포커스가 간다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await fillAllButDates(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    expect(calendar()).toHaveAccessibleDescription('작업일을 1일 이상 고르세요.');
    expect(calendar()).toHaveFocus();
  });

  it('[JOB-01] Given 설명만 길이 한도를 넘음, When [등록], Then 설명에 포커스가 간다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await fillAll(user);
    await user.clear(screen.getByLabelText(/^설명(\(선택\))?$/));
    await user.click(screen.getByLabelText(/^설명(\(선택\))?$/));
    await user.paste('가'.repeat(2001));
    await user.click(screen.getByRole('button', { name: '등록' }));

    expect(screen.getByLabelText(/^설명(\(선택\))?$/)).toHaveAccessibleDescription(
      '설명은 2,000자 이하로 입력하세요.',
    );
    expect(createBodies(fetchMock)).toHaveLength(0);
    expect(screen.getByLabelText(/^설명(\(선택\))?$/)).toHaveFocus();
  });

  it('[JOB-01] Given 등록이 400 INVALID_INPUT이고 fieldErrors에 workDates, When [등록], Then 달력 아래 서버 문구가 보이고 입력값이 유지된다', async () => {
    const user = setupUser();
    const serverMessage = '작업일 범위를 벗어났습니다. 등록 가능한 날짜를 다시 고르세요.';
    enter(
      newJobApi({
        create: failure(400, 'INVALID_INPUT', [{ field: 'workDates', message: serverMessage }]),
      }),
    );
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(calendar()).toHaveAccessibleDescription(serverMessage));
    expect(screen.getByLabelText('제목')).toHaveValue(CREATED.title);
    expect(removeButton('2026-12-15')).toBeVisible();
    expect(currentLocation()).toBe('/jobs/new');
  });

  it('[JOB-01] Given 첫 등록이 503으로 끝남, When [등록]을 다시 누름, Then 두 POST /api/jobs가 같은 Idempotency-Key(영문자·숫자·- 1~64자)를 보낸다', async () => {
    const user = setupUser();
    const answers = [failure(503, 'SERVICE_UNAVAILABLE'), ok(201, CREATED)];
    const { fetchMock } = enter(
      newJobApi({ create: () => (answers.shift() ?? ok(201, CREATED))() }),
    );
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));
    await waitFor(() => expect(createKeys(fetchMock)).toHaveLength(1));
    await waitFor(() =>
      expect(screen.getByRole('button', { name: '등록' })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );
    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(currentLocation()).toBe('/my/jobs'));
    const keys = createKeys(fetchMock);
    expect(keys).toHaveLength(2);
    expect(keys[0]).toMatch(/^[A-Za-z0-9-]{1,64}$/);
    expect(keys[1]).toBe(keys[0]);
  });

  it('[JOB-01] Given 등록을 마친 뒤 등록 화면을 다시 엶, When [등록], Then 새 화면은 앞 화면과 다른 Idempotency-Key를 보낸다', async () => {
    const user = setupUser();
    const first = enter();
    await loaded();
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));
    await waitFor(() => expect(currentLocation()).toBe('/my/jobs'));
    cleanup();

    const second = enter();
    await loaded();
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));
    await waitFor(() => expect(currentLocation()).toBe('/my/jobs'));

    const firstKeys = createKeys(first.fetchMock);
    const secondKeys = createKeys(second.fetchMock);
    expect(firstKeys).toHaveLength(1);
    expect(secondKeys).toHaveLength(1);
    expect(secondKeys[0]).toMatch(/^[A-Za-z0-9-]{1,64}$/);
    expect(secondKeys[0]).not.toBe(firstKeys[0]);
  });

  it('[JOB-01] Given 등록이 400 INVALID_INPUT이고 화면에 없는 field, When [등록], Then 폼 상단 오류 박스 "입력값을 확인해 주세요."다', async () => {
    const user = setupUser();
    enter(
      newJobApi({
        create: failure(400, 'INVALID_INPUT', [{ field: 'unknown', message: '서버 문구' }]),
      }),
    );
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(queryAlert()).not.toBeNull());
    expect(queryAlert()).toHaveTextContent('입력값을 확인해 주세요.');
    expect(screen.queryByText('서버 문구')).not.toBeInTheDocument();
  });

  it('[JOB-01] Given 공고 등록 폼, When 렌더, Then "시작 시간"과 "끝나는 시간" 입력, "쉬는 시간" 선택이 있고 쉬는 시간은 "없음"이다', async () => {
    enter();
    await loaded();

    expect(screen.getByLabelText('시작 시간')).toBeInTheDocument();
    expect(screen.getByLabelText('끝나는 시간')).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: '쉬는 시간' })).toHaveTextContent('없음');
  });

  it('[JOB-01] Given 필수 값을 채운 폼, When [등록], Then POST /api/jobs 본문에 startTime과 endTime이 있다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(createBodies(fetchMock)).toHaveLength(1));
    expect(createBodies(fetchMock)[0]).toHaveProperty('startTime', '08:00');
    expect(createBodies(fetchMock)[0]).toHaveProperty('endTime', '17:00');
  });

  it('[JOB-01] Given 시작 시간을 비운 폼, When [등록], Then 시작 시간 아래에 필수 문구가 보이고 요청을 보내지 않는다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await fillAll(user);
    await user.clear(screen.getByLabelText('시작 시간'));
    await user.click(screen.getByRole('button', { name: '등록' }));

    expect(screen.getByLabelText('시작 시간')).toHaveAccessibleDescription(REQUIRED);
    expect(createBodies(fetchMock)).toHaveLength(0);
  });

  it('[JOB-01] Given 입력을 모두 채움, When [등록]이 진행 중, Then [등록]과 [취소]가 비활성이다', async () => {
    const user = setupUser();
    enter(newJobApi({ create: () => new Promise<Response>(() => {}) }));
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() =>
      expect(screen.getByRole('button', { name: '등록' })).toHaveAttribute('aria-disabled', 'true'),
    );
    expect(screen.getByRole('button', { name: '취소' })).toHaveAttribute('aria-disabled', 'true');
  });

  it('(ID 없음) Given 제목을 친 상태, When [취소], Then "작성을 그만할까요?" 창이 뜨고 계속 쓰기는 머물고 나가기는 /my/jobs로 간다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    await user.type(screen.getByLabelText('제목'), '사과');

    await user.click(screen.getByRole('button', { name: '취소' }));

    const dialog = await screen.findByRole('alertdialog', { name: '작성을 그만할까요?' });
    await user.click(within(dialog).getByRole('button', { name: '계속 쓰기' }));
    expect(currentLocation()).toBe('/jobs/new');
    await user.click(screen.getByRole('button', { name: '취소' }));
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '나가기' }),
    );
    expect(currentLocation()).toBe('/my/jobs');
  });

  it('[JOB-01] Given [취소], When 클릭, Then /my/jobs로 이동한다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await user.click(screen.getByRole('button', { name: '취소' }));

    expect(currentLocation()).toBe('/my/jobs');
  });
});

describe('공고 등록 /jobs/new 급여와 미리보기', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  const preview = () => within(screen.getByRole('complementary', { name: '미리보기' }));

  async function setTime(user: UserEvent, label: string, time: string): Promise<void> {
    await user.clear(screen.getByLabelText(label));
    await user.type(screen.getByLabelText(label), time);
  }

  async function payHourly(user: UserEvent, wage: string): Promise<void> {
    await user.click(screen.getByRole('radio', { name: '시급' }));
    await pasteInto(user, screen.getByLabelText('시급(원)'), wage);
  }

  it('[JOB-01] Given 시급 12,000원과 09:00~13:00, When 미리보기를 보고 [등록], Then "하루 48,000원"이 보이고 본문에 hourlyWage만 있다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    await fillAll(user);
    await setTime(user, '시작 시간', '09:00');
    await setTime(user, '끝나는 시간', '13:00');
    await payHourly(user, '12,000');

    expect(preview().getByText('하루 48,000원')).toBeVisible();
    expect(preview().getByText('09:00~13:00')).toBeVisible();
    expect(preview().getByText('4시간')).toBeVisible();

    await user.click(screen.getByRole('button', { name: '등록' }));
    await waitFor(() => expect(createBodies(fetchMock)).toHaveLength(1));
    expect(createBodies(fetchMock)[0]).toMatchObject({
      hourlyWage: 12000,
      startTime: '09:00',
      endTime: '13:00',
    });
    expect(createBodies(fetchMock)[0]).not.toHaveProperty('dailyWage');
  });

  it('[JOB-01] Given 나누어떨어지지 않는 시급과 쉬는 시간, When 미리보기를 봄, Then 쉬는 시간을 뺀 시간으로 원 단위를 올려 보인다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    await fillAll(user);
    await setTime(user, '시작 시간', '08:00');
    await setTime(user, '끝나는 시간', '16:50');
    await pickOption(user, '쉬는 시간', '30분');
    await payHourly(user, '10010');

    expect(preview().getByText('8시간 20분')).toBeVisible();
    expect(preview().getByText('하루 83,417원')).toBeVisible();
  });

  it('[JOB-01] Given 끝나는 시간만 빈 일당 공고, When 끝나는 시간을 넣음, Then 그때 미리보기가 보인다', async () => {
    const guide = '작업일과 시간, 급여, 모집 인원을 넣으면 보여요.';
    const user = setupUser();
    enter();
    await loaded();
    await fillAll(user);
    await user.clear(screen.getByLabelText('끝나는 시간'));
    await user.tab();
    expect(preview().getByText(guide)).toBeVisible();

    await user.type(screen.getByLabelText('끝나는 시간'), '17:00');

    expect(preview().queryByText(guide)).not.toBeInTheDocument();
    expect(preview().getByText('08:00~17:00')).toBeVisible();
  });

  it('[JOB-01] Given 시급을 적은 폼, When 일당으로 바꿔 [등록], Then 본문에 dailyWage만 있다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    await fillAll(user);
    await payHourly(user, '12000');
    await user.click(screen.getByRole('radio', { name: '일당' }));

    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(createBodies(fetchMock)).toHaveLength(1));
    expect(createBodies(fetchMock)[0]).toMatchObject({ dailyWage: 120000 });
    expect(createBodies(fetchMock)[0]).not.toHaveProperty('hourlyWage');
  });

  it('[JOB-01] Given 금액 "115000"을 적음, When 포커스가 빠지고 [등록], Then 화면은 "115,000"이고 115000을 보낸다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    await fillAll(user);
    const wage = screen.getByLabelText('일당(원)');
    await user.clear(wage);
    await user.type(wage, '115000');
    await user.tab();

    expect(wage).toHaveValue('115,000');
    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(createBodies(fetchMock)).toHaveLength(1));
    expect(createBodies(fetchMock)[0]).toMatchObject({ dailyWage: 115000 });
  });

  it('[JOB-01] Given 일당 115,000원, 3명, 2일, When 렌더, Then 한 사람이 받는 돈과 모두 더한 돈이 보인다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    await fillAll(user);
    await user.clear(screen.getByLabelText('일당(원)'));
    await user.type(screen.getByLabelText('일당(원)'), '115000');

    expect(screen.getByText('115,000원', { selector: '.pay-summary b' })).toBeVisible();
    expect(screen.getByText('690,000원', { selector: '.pay-summary b' })).toBeVisible();
  });

  it.each([
    [
      '끝나는 시간이 시작 시간과 같음',
      '08:00',
      '없음',
      '끝나는 시간',
      '끝나는 시간은 시작 시간보다 늦게 입력하세요.',
    ],
    [
      '쉬는 시간이 일하는 시간과 같음',
      '08:30',
      '30분',
      '쉬는 시간',
      '쉬는 시간은 일하는 시간보다 짧게 입력하세요.',
    ],
  ])(
    '[JOB-01] Given %s, When [등록], Then 문구가 보이고 요청하지 않는다',
    async (_name, end, rest, label, message) => {
      const user = setupUser();
      const { fetchMock } = enter();
      await loaded();
      await fillAll(user);
      await setTime(user, '끝나는 시간', end);
      await pickOption(user, '쉬는 시간', rest);

      await user.click(screen.getByRole('button', { name: '등록' }));

      expect(screen.getByText(message)).toBeVisible();
      expect(screen.getByLabelText(label, { selector: 'input, [role="combobox"]' })).toHaveFocus();
      expect(createBodies(fetchMock)).toHaveLength(0);
    },
  );

  it.each([
    ['5,005', '시급은 5,000~100,000원 사이에서 10원 단위로 입력하세요.'],
    ['100,000', '시급으로 계산한 하루 급여가 10,000~1,000,000원이 되게 시급이나 시간을 고치세요.'],
  ])(
    '[JOB-01] Given 08:00~19:00에 시급 %s원, When [등록], Then 시급 아래 "%s"이고 요청하지 않는다',
    async (wage, message) => {
      const user = setupUser();
      const { fetchMock } = enter();
      await loaded();
      await fillAll(user);
      await setTime(user, '끝나는 시간', '19:00');
      await payHourly(user, wage);

      await user.click(screen.getByRole('button', { name: '등록' }));

      expect(screen.getByLabelText('시급(원)')).toHaveAccessibleDescription(message);
      expect(createBodies(fetchMock)).toHaveLength(0);
    },
  );

  it('[JOB-01] Given 시급의 하루 급여 오류, When 끝나는 시간이나 쉬는 시간을 고침, Then 시급 오류가 사라진다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    await fillAll(user);
    await setTime(user, '끝나는 시간', '19:00');
    await payHourly(user, '100,000');
    const wage = screen.getByLabelText('시급(원)');
    await user.click(screen.getByRole('button', { name: '등록' }));
    expect(wage).toHaveAccessibleDescription(/하루 급여가/);

    await setTime(user, '끝나는 시간', '17:00');
    expect(wage).not.toHaveAccessibleDescription(/하루 급여가/);

    await setTime(user, '끝나는 시간', '19:00');
    expect(wage).toHaveAccessibleDescription(/하루 급여가/);
    await pickOption(user, '쉬는 시간', '1시간');
    expect(wage).not.toHaveAccessibleDescription(/하루 급여가/);
  });

  it('[JOB-01] Given 쉬는 시간이 일하는 시간과 같은 오류, When 끝나는 시간을 늦춤, Then 쉬는 시간 오류가 사라진다', async () => {
    const message = '쉬는 시간은 일하는 시간보다 짧게 입력하세요.';
    const user = setupUser();
    enter();
    await loaded();
    await fillAll(user);
    await setTime(user, '끝나는 시간', '08:30');
    await pickOption(user, '쉬는 시간', '30분');
    await user.click(screen.getByRole('button', { name: '등록' }));
    expect(screen.getByText(message)).toBeVisible();

    await setTime(user, '끝나는 시간', '12:00');

    expect(screen.queryByText(message)).not.toBeInTheDocument();
  });

  it('[JOB-01] Given 끝나는 시간과 급여 방식이 없던 때의 초안, When 등록 화면을 엶, Then 있던 값은 채워지고 새 항목은 기본값이다', async () => {
    sessionStorage.setItem(
      'draft.job-new',
      JSON.stringify({
        memberId: 1,
        requestKey: 'old-draft-key',
        savedAt: Date.now(),
        values: { title: '옛 초안 사과 수확', startTime: '07:30', dailyWage: '115000' },
      }),
    );
    enter();
    await loaded();

    expect(screen.getByLabelText('제목')).toHaveValue('옛 초안 사과 수확');
    expect(screen.getByLabelText('시작 시간')).toHaveValue('오전 7:30');
    expect(screen.getByRole('radio', { name: '일당' })).toBeChecked();
    expect(screen.getByLabelText('일당(원)')).toHaveValue('115000');
    expect(screen.getByLabelText('끝나는 시간')).toHaveValue('');
    expect(screen.getByRole('combobox', { name: '쉬는 시간' })).toHaveTextContent('없음');
  });
});

describe('공고 등록 /jobs/new 사진', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[JOB-02] Given 허용하지 않는 형식 파일 선택, When 선택, Then 목록에 그 파일과 5절 형식 문구가 보이고 업로드 대상에서 빠진다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('farm.gif'),
      photo('orchard.jpg'),
    ]);

    expect(fileItem('farm.gif')).toHaveTextContent(
      'jpg, jpeg, png 파일을 고르세요(확장자 대소문자 무관).',
    );
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(currentLocation()).toBe('/my/jobs'));
    expect(uploadedNames(fetchMock)).toEqual(['orchard.jpg']);
  });

  it('[JOB-01] Given 일당에 150,000, When 등록, Then 쉼표를 지운 150000을 보낸다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    await fillAll(user);
    await user.clear(screen.getByLabelText('일당(원)'));
    await user.type(screen.getByLabelText('일당(원)'), '150,000');

    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(createBodies(fetchMock)).toHaveLength(1));
    expect(createBodies(fetchMock)[0]).toMatchObject({ dailyWage: 150000 });
  });

  it('[JOB-02] Given 파일당 크기(PRD 6절)를 넘는 파일 선택, When 선택, Then 5절 크기 문구가 그 항목에 보인다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('big.jpg', 5 * 1024 * 1024 + 1),
      photo('small.jpg'),
    ]);

    expect(fileItem('big.jpg')).toHaveTextContent('파일당 5MB 이하로 올려 주세요.');
    expect(fileItem('small.jpg')).not.toHaveTextContent('5MB');
  });

  it('[JOB-02] Given 장수 한도(PRD 6절)를 넘게 선택, When 선택, Then 넘친 파일에 5절 장수 문구가 보인다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await user.upload(
      screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }),
      ['1.jpg', '2.jpg', '3.jpg', '4.jpg', '5.jpg', '6.jpg'].map((name) => photo(name)),
    );

    expect(fileItem('6.jpg')).toHaveTextContent('사진은 공고당 5장까지입니다.');
    expect(fileItem('5.jpg')).not.toHaveTextContent('사진은 공고당');
  });

  it('[JOB-02] Given 사진 2장과 등록 성공, When 업로드, Then POST /api/jobs/{id}/files를 한 장씩 차례로 2번 부르고 모두 성공하면 /my/jobs로 이동한다', async () => {
    const user = setupUser();
    let releaseFirst: () => void = () => {};
    const firstHeld = new Promise<Response>((resolve) => {
      releaseFirst = () => resolve(json(201, jobFileOf(900)));
    });
    const { fetchMock } = enter(newJobApi({ uploads: [() => firstHeld] }));
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('a.jpg'),
      photo('b.png'),
    ]);
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    await waitFor(() => expect(uploadedNames(fetchMock)).toEqual(['a.jpg']));
    expect(currentLocation()).toBe('/jobs/new');
    releaseFirst();

    await waitFor(() => expect(currentLocation()).toBe('/my/jobs'));
    expect(uploadedNames(fetchMock)).toEqual(['a.jpg', 'b.png']);
    expect(screen.getByText('공고를 올렸어요')).toBeVisible();
  });

  it('[JOB-02] Given 사진 2장 중 두 번째가 400 FILE_INVALID, When 업로드, Then 첫 사진은 그대로 두고 토스트 "사진 1장을 올리지 못했어요. 수정 화면에서 다시 올려 주세요." 뒤 /jobs/:id/edit로 이동한다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(
      newJobApi({ uploads: [ok(201, jobFileOf(900)), failure(400, 'FILE_INVALID')] }),
    );
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('a.jpg'),
      photo('b.png'),
    ]);
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    expect(await screen.findByText(PHOTO_FAILED_TOAST)).toBeVisible();
    expect(currentLocation()).toBe('/jobs/101/edit');
    expect(requestsOf(fetchMock).filter((request) => request.startsWith('DELETE'))).toEqual([]);
    expect(uploadedNames(fetchMock)).toEqual(['a.jpg', 'b.png']);
  });

  it('[JOB-02] Given 사진 업로드가 413 PAYLOAD_TOO_LARGE, When 업로드, Then 실패 수에 포함되어 같은 토스트와 이동이다', async () => {
    const user = setupUser();
    enter(newJobApi({ uploads: [failure(413, 'PAYLOAD_TOO_LARGE')] }));
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('a.jpg'),
      photo('b.png'),
    ]);
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));

    expect(await screen.findByText(PHOTO_FAILED_TOAST)).toBeVisible();
    expect(currentLocation()).toBe('/jobs/101/edit');
  });

  function held(response: () => Response): { answer: Answer; release: () => void } {
    let release: () => void = () => {};
    const promise = new Promise<Response>((resolve) => {
      release = () => resolve(response());
    });
    return { answer: () => promise, release: () => release() };
  }

  async function submitAndLeave(user: UserEvent, sent: () => void): Promise<void> {
    await loaded();
    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('a.jpg'),
      photo('b.png'),
    ]);
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록' }));
    await waitFor(sent);
    await user.click(screen.getByRole('link', { name: /^알림/ }));
    await user.click(await screen.findByRole('button', { name: '나가기' }));
    await waitFor(() => expect(currentLocation()).not.toBe('/jobs/new'));
  }

  it('[JOB-02] Given 등록 응답 전에 다른 화면으로 나감, When 등록이 성공, Then 고른 사진을 모두 올리고 알리며 화면을 옮기지 않는다', async () => {
    const user = setupUser();
    const create = held(() => json(201, CREATED));
    const { fetchMock } = enter(newJobApi({ create: create.answer }));
    await submitAndLeave(user, () => expect(createBodies(fetchMock)).toHaveLength(1));
    const left = currentLocation();

    create.release();

    expect(await screen.findByText('공고를 올렸어요')).toBeVisible();
    expect(uploadedNames(fetchMock)).toEqual(['a.jpg', 'b.png']);
    expect(currentLocation()).toBe(left);
  });

  it('[JOB-02] Given 사진을 올리는 중에 다른 화면으로 나감, When 업로드가 모두 끝남, Then 알리고 화면을 옮기지 않는다', async () => {
    const user = setupUser();
    const first = held(() => json(201, jobFileOf(900)));
    const { fetchMock } = enter(newJobApi({ uploads: [first.answer] }));
    await submitAndLeave(user, () => expect(uploadedNames(fetchMock)).toEqual(['a.jpg']));
    const left = currentLocation();

    first.release();

    expect(await screen.findByText('공고를 올렸어요')).toBeVisible();
    expect(uploadedNames(fetchMock)).toEqual(['a.jpg', 'b.png']);
    expect(currentLocation()).toBe(left);
  });

  it('[JOB-02] Given 사진을 올리는 중에 다른 화면으로 나감, When 한 장이 실패, Then 실패를 알리고 화면을 옮기지 않는다', async () => {
    const user = setupUser();
    const first = held(() => json(400, { code: 'FILE_INVALID', message: '', fieldErrors: [] }));
    const { fetchMock } = enter(newJobApi({ uploads: [first.answer] }));
    await submitAndLeave(user, () => expect(uploadedNames(fetchMock)).toEqual(['a.jpg']));
    const left = currentLocation();

    first.release();

    expect(await screen.findByText(PHOTO_FAILED_TOAST)).toBeVisible();
    expect(currentLocation()).toBe(left);
  });
});

describe('공고 등록 /jobs/new 목록', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given 사진 목록, When 항목 [x], Then 그 파일이 목록에서 빠진다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('a.jpg'),
      photo('b.png'),
    ]);
    await user.click(screen.getByRole('button', { name: 'a.jpg 삭제' }));

    const list = screen.getByRole('list', { name: '사진 목록' });
    expect(within(list).getAllByRole('listitem')).toHaveLength(1);
    expect(within(list).getByText('b.png')).toBeVisible();
  });
});
