import { focusManager } from '@tanstack/react-query';
import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent, { type UserEvent } from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { loadKakaoMaps } from '../../lib/kakao';
import { AppRoutes } from '../../routes/AppRoutes';
import { installKakaoFake, type KakaoFake } from '../../testing/kakaoFake';
import {
  type ResponseBody,
  currentLocation,
  expireSession,
  json,
  renderAt,
  requestsOf,
  urlOf,
  type ApiHandler,
  queryAnyDialog,
} from '../../testing/session';
import { removeButton } from '../../testing/calendar';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';
import type { FieldError } from '../../api/apiError';
import { codeItem } from '../../testing/codes';
import { jobDetailOf, jobFileOf } from '../../testing/fixtures';

const INVALID_STATE = '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.';
const FILE_INVALID =
  '올리지 못한 사진이에요. jpg, jpeg, png 형식인지, 파일 이름이 255자 이하인지, 공고당 5장을 넘지 않았는지 확인해 주세요.';
const PAYLOAD_TOO_LARGE = '파일이 너무 커요. 5MB 이하로 올려 주세요.';
const PHOTO_QUOTA = '사진 용량을 다 썼어요. 모집 중인 공고의 사진을 지운 뒤 다시 올려 주세요.';
const TOO_MANY_UPLOADS = '이미 올리고 있는 사진이 있어요. 다 올라간 뒤 다시 올려 주세요.';
const GENERIC = '잠시 문제가 생겼어요. 다시 시도해 주세요.';

vi.mock('../../lib/kakao', () => ({ loadKakaoMaps: vi.fn() }));

let fake: KakaoFake;

beforeEach(() => {
  vi.mocked(loadKakaoMaps).mockReset();
  fake = installKakaoFake();
});

const CODES: Record<string, components['schemas']['CodeItem'][]> = {
  '/api/codes/REGION': [codeItem('REGION', '47', '경북'), codeItem('REGION', '48', '경남')],
  '/api/codes/CROP': [codeItem('CROP', 'FRUIT', '과수')],
  '/api/codes/WORK_TYPE': [codeItem('WORK_TYPE', 'HARVEST', '수확')],
};

const DETAIL = {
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
  thumbnailFileId: 55,
  createdAt: '2026-12-10T12:00:00+09:00',
  editable: null,
  deletable: null,
  address: '경북 안동시 임동면 사과로 12',
  latitude: 36.5,
  longitude: 128.7,
  startTime: '08:00',
  description: '점심 제공',
  workDates: ['2026-12-15', '2026-12-17'],
  files: [{ id: 55, originalName: 'orchard.jpg', contentType: 'image/jpeg', sizeBytes: 1000 }],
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

function inOrder(first: Answer, ...rest: Answer[]): Answer {
  const answers = [first, ...rest];
  let index = 0;
  return () => {
    const answer = answers[Math.min(index, answers.length - 1)] ?? first;
    index += 1;
    return answer();
  };
}

function editApi({
  detail = ok(200, DETAIL),
  patch = ok(200, DETAIL),
  upload = ok(201, jobFileOf(56)),
  remove = () => new Response(null, { status: 204 }),
}: { detail?: Answer; patch?: Answer; upload?: Answer; remove?: Answer } = {}): ApiHandler {
  return ({ method, url }) => {
    const codes = CODES[url];
    if (method === 'GET' && codes !== undefined) {
      return Promise.resolve(json(200, codes));
    }
    if (method === 'GET' && url === '/api/jobs/101') {
      return Promise.resolve(detail());
    }
    if (method === 'PATCH' && url === '/api/jobs/101') {
      return Promise.resolve(patch());
    }
    if (method === 'POST' && url === '/api/jobs/101/files') {
      return Promise.resolve(upload());
    }
    if (method === 'DELETE' && url === '/api/jobs/101/files/55') {
      return Promise.resolve(remove());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler = editApi()) {
  return renderAt({ path: '/jobs/101/edit', session: 'USER', routes: <AppRoutes />, handle });
}

type FetchMock = ReturnType<typeof enter>['fetchMock'];

function setupUser(): UserEvent {
  return userEvent.setup({ applyAccept: false });
}

async function loaded(): Promise<void> {
  await screen.findByRole('heading', { name: '공고 수정' });
  await screen.findByRole('combobox', { name: '지역' });
  await screen.findByRole('combobox', { name: '품목' });
  await screen.findByRole('combobox', { name: '작업 종류' });
}

function patchBodies(fetchMock: FetchMock): unknown[] {
  return fetchMock.mock.calls
    .filter(([input, init]) => urlOf(input) === '/api/jobs/101' && init?.method === 'PATCH')
    .map(([, init]): unknown =>
      typeof init?.body === 'string' ? JSON.parse(init.body) : undefined,
    );
}

function count(fetchMock: FetchMock, request: string): number {
  return requestsOf(fetchMock).filter((sent) => sent === request).length;
}

function photo(name: string): File {
  return new File([new Uint8Array(10)], name, { type: 'image/jpeg' });
}

function fileItem(name: string): HTMLElement {
  const item = screen.getByRole('button', { name: `${name} 삭제` }).closest('li');
  if (item === null) {
    throw new Error(`${name} 항목이 없습니다.`);
  }
  return item;
}

async function changeTitle(user: UserEvent, title: string): Promise<void> {
  await user.clear(screen.getByLabelText('제목'));
  await user.type(screen.getByLabelText('제목'), title);
}

function expectDisabled(element: HTMLElement): void {
  expect(element.hasAttribute('disabled') || element.getAttribute('aria-disabled') === 'true').toBe(
    true,
  );
}

const RESTRICTED_LABELS = [
  '제목',
  '지역',
  '품목',
  '작업 종류',
  '주소',
  '시작 시간',
  '끝나는 시간',
  '쉬는 시간',
  '날짜별 모집 인원(명)',
  '일당(원)',
];

describe('공고 수정 /jobs/:id/edit 화면', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[JOB-01] Given JobDetail, When 렌더, Then 입력 초기값이 조회 결과로 채워진다', async () => {
    enter();
    await loaded();

    expect(screen.getByLabelText('제목')).toHaveValue(DETAIL.title);
    expect(screen.getByRole('combobox', { name: '지역' })).toHaveTextContent('경북');
    expect(screen.getByRole('combobox', { name: '품목' })).toHaveTextContent('과수');
    expect(screen.getByRole('combobox', { name: '작업 종류' })).toHaveTextContent('수확');
    expect(screen.getByLabelText('주소')).toHaveValue(DETAIL.address);
    expect(screen.getByLabelText('시작 시간')).toHaveValue('오전 8:00');
    expect(screen.getByLabelText('끝나는 시간')).toHaveValue('');
    expect(screen.getByLabelText('날짜별 모집 인원(명)')).toHaveValue('3');
    expect(screen.getByLabelText('일당(원)')).toHaveValue('120,000');
    expect(screen.getByLabelText(/^설명(\(선택\))?$/)).toHaveValue('점심 제공');
    expect(removeButton('2026-12-15')).toBeVisible();
    expect(removeButton('2026-12-17')).toBeVisible();
    expect(screen.getByRole('list', { name: '고른 날짜 2일' })).toBeVisible();
    expect(fileItem('orchard.jpg')).toBeVisible();
    expect(fileItem('orchard.jpg').querySelector('img')).toHaveAttribute(
      'src',
      '/api/files/55/thumbnail',
    );
  });

  it('[JOB-01] Given 제목만 고치다 401, When 다시 열었을 때 그사이 일당이 바뀜, Then 고치던 제목과 안내가 보이고 일당은 새 값이며 제목만 PATCH한다', async () => {
    const user = setupUser();
    const first = enter();
    await loaded();
    await changeTitle(user, '배 수확 일손 구합니다');
    await expireSession(first);

    const { fetchMock } = enter(editApi({ detail: ok(200, { ...DETAIL, dailyWage: 150000 }) }));
    await loaded();

    expect(screen.getByLabelText('제목')).toHaveValue('배 수확 일손 구합니다');
    expect(screen.getByText('로그아웃되기 전에 쓰던 내용을 불러왔어요.')).toBeVisible();
    expect(screen.getByLabelText('일당(원)')).toHaveValue('150,000');
    expect(sessionStorage).toHaveLength(0);
    await user.click(screen.getByRole('button', { name: '저장' }));
    await waitFor(() =>
      expect(patchBodies(fetchMock)).toEqual([{ title: '배 수확 일손 구합니다' }]),
    );
  });

  it('[JOB-01] Given 일당에 쉼표를 넣음, When 저장, Then 값이 같으면 바꾼 내용이 없고 다르면 쉼표를 지운 숫자를 PATCH한다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    const wage = screen.getByLabelText('일당(원)');

    await user.clear(wage);
    await user.type(wage, '120,000');
    expect(screen.getByText('바꾼 내용이 없어요.')).toBeVisible();

    await user.clear(wage);
    await user.type(wage, '150,000');
    await user.click(screen.getByRole('button', { name: '저장' }));
    await waitFor(() => expect(patchBodies(fetchMock)).toEqual([{ dailyWage: 150000 }]));
  });

  it('[JOB-01] Given 끝나는 시간이 없는 옛 공고, When 설명만 고쳐 [저장], Then 설명만 PATCH한다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    expect(screen.getByLabelText('끝나는 시간')).toHaveValue('');

    await user.type(screen.getByLabelText(/^설명(\(선택\))?$/), ' 장갑을 드려요');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() =>
      expect(patchBodies(fetchMock)).toEqual([{ description: '점심 제공 장갑을 드려요' }]),
    );
  });

  it('[JOB-01] Given 끝나는 시간이 없는 옛 공고, When 시급으로 바꿔 [저장], Then 끝나는 시간 아래 필수 문구가 보이고 요청하지 않는다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await user.click(screen.getByRole('radio', { name: '시급' }));
    await user.type(screen.getByLabelText('시급(원)'), '12000');
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(screen.getByLabelText('끝나는 시간')).toHaveAccessibleDescription(
      '필수 항목입니다. 값을 입력하거나 고르세요.',
    );
    expect(patchBodies(fetchMock)).toHaveLength(0);
  });

  it('[JOB-01] Given 시급으로 바꿔 생긴 끝나는 시간 오류, When 일당으로 되돌림, Then 끝나는 시간 오류가 사라진다', async () => {
    const message = '필수 항목입니다. 값을 입력하거나 고르세요.';
    const user = setupUser();
    enter();
    await loaded();
    await user.click(screen.getByRole('radio', { name: '시급' }));
    await user.type(screen.getByLabelText('시급(원)'), '12000');
    await user.click(screen.getByRole('button', { name: '저장' }));
    expect(screen.getByLabelText('끝나는 시간')).toHaveAccessibleDescription(message);

    await user.click(screen.getByRole('radio', { name: '일당' }));

    expect(screen.getByLabelText('끝나는 시간')).not.toHaveAccessibleDescription(message);
  });

  it('[JOB-01] Given 시급 공고, When 쉬는 시간과 급여 방식을 바꿔 [저장], Then 시급이 채워져 있고 바꾼 값과 dailyWage만 PATCH한다', async () => {
    const user = setupUser();
    const hourly = { hourlyWage: 12000, dailyWage: 48000, endTime: '12:20', restMinutes: 20 };
    const { fetchMock } = enter(editApi({ detail: ok(200, { ...DETAIL, ...hourly }) }));
    await loaded();
    expect(screen.getByRole('radio', { name: '시급' })).toBeChecked();
    expect(screen.getByLabelText('시급(원)')).toHaveValue('12,000');
    expect(screen.getByRole('combobox', { name: '쉬는 시간' })).toHaveTextContent('20분');
    expect(screen.getByText('바꾼 내용이 없어요.')).toBeVisible();

    await user.click(screen.getByRole('combobox', { name: '쉬는 시간' }));
    await user.click(await screen.findByRole('option', { name: '1시간' }));
    await user.click(screen.getByRole('radio', { name: '일당' }));
    await user.type(screen.getByLabelText('일당(원)'), '50,000');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() =>
      expect(patchBodies(fetchMock)).toEqual([{ restMinutes: 60, dailyWage: 50000 }]),
    );
  });

  it('[JOB-01] Given 쉬는 시간 20분인 공고, When 1시간으로 바꿨다가 20분을 다시 고름, Then 바꾼 내용이 없는 상태로 돌아온다', async () => {
    const user = setupUser();
    enter(editApi({ detail: ok(200, { ...DETAIL, endTime: '17:00', restMinutes: 20 }) }));
    await loaded();
    const rest = screen.getByRole('combobox', { name: '쉬는 시간' });

    await user.click(rest);
    await user.click(await screen.findByRole('option', { name: '1시간' }));
    expect(screen.queryByText('바꾼 내용이 없어요.')).not.toBeInTheDocument();
    await user.click(rest);
    await user.click(await screen.findByRole('option', { name: '20분' }));

    expect(rest).toHaveTextContent('20분');
    expect(screen.getByText('바꾼 내용이 없어요.')).toBeVisible();
  });

  it('[JOB-01] Given 첫 작업일 3명 중 2명을 수락한 공고, When 수정 화면을 엶, Then 미리보기에 남은 1자리가 보인다', async () => {
    const dateSlots = DETAIL.workDates.map((workDate) => ({
      workDate,
      acceptedCount: 2,
      remaining: 1,
      pendingCount: 0,
    }));
    enter(editApi({ detail: ok(200, { ...DETAIL, dateSlots, hasActiveApplications: true }) }));
    await loaded();

    const preview = within(screen.getByRole('complementary', { name: '미리보기' }));
    expect(preview.getByText('1자리 남음')).toBeVisible();
  });

  it('[JOB-01] Given 제목과 설명을 고치다 401, When 그사이 지원이 들어온 공고를 다시 엶, Then 고칠 수 있는 설명만 되살린다', async () => {
    const user = userEvent.setup();
    const first = enter();
    await loaded();
    await changeTitle(user, '배 수확 일손 구합니다');
    await user.type(screen.getByLabelText(/^설명(\(선택\))?$/), ' 장갑을 드려요');
    await expireSession(first);

    enter(editApi({ detail: ok(200, { ...DETAIL, hasActiveApplications: true }) }));
    await loaded();

    expect(screen.getByLabelText('제목')).toHaveValue(DETAIL.title);
    expect(screen.getByLabelText(/^설명(\(선택\))?$/)).toHaveValue('점심 제공 장갑을 드려요');
    expect(screen.getByRole('button', { name: '저장' })).toBeEnabled();
  });

  it('[JOB-01] Given poster.id가 내 id가 아님, When 렌더, Then 권한 없음 화면이다', async () => {
    enter(
      editApi({
        detail: ok(200, { ...DETAIL, posterId: 12, poster: { ...DETAIL.poster, id: 12 } }),
      }),
    );

    expect(await screen.findByRole('heading', { name: '접근 권한이 없어요.' })).toBeVisible();
    expect(screen.queryByRole('form', { name: '공고 수정' })).not.toBeInTheDocument();
  });

  it('[JOB-01] Given 조회 404, When 렌더, Then "공고를 찾을 수 없어요."와 /jobs 링크다', async () => {
    enter(editApi({ detail: failure(404, 'NOT_FOUND') }));

    expect(await screen.findByRole('heading', { name: '공고를 찾을 수 없어요.' })).toBeVisible();
    expect(screen.getByRole('link', { name: '목록으로' })).toHaveAttribute('href', '/jobs');
  });

  it.each(['CLOSED', 'COMPLETED', 'CANCELED', 'HIDDEN'] as const)(
    '[JOB-01] Given status %s, When 렌더, Then 폼 대신 "수정할 수 없는 상태예요."와 /my/jobs 링크다',
    async (status) => {
      enter(editApi({ detail: ok(200, { ...DETAIL, status }) }));

      expect(
        await screen.findByRole('heading', { name: '수정할 수 없는 상태예요.' }),
      ).toBeVisible();
      expect(within(screen.getByRole('main')).getByRole('link')).toHaveAttribute(
        'href',
        '/my/jobs',
      );
      expect(screen.queryByRole('form', { name: '공고 수정' })).not.toBeInTheDocument();
    },
  );

  it('[JOB-01] (E-04) Given status OPEN, hasActiveApplications true, When 렌더, Then description과 사진만 입력할 수 있고 나머지 입력은 비활성이다', async () => {
    enter(editApi({ detail: ok(200, { ...DETAIL, status: 'OPEN', hasActiveApplications: true }) }));
    await loaded();

    for (const label of RESTRICTED_LABELS) {
      expectDisabled(screen.getByLabelText(label, { selector: 'input, [role="combobox"]' }));
    }
    expect(screen.getByText('지원한 사람이 있어서 설명과 사진만 바꿀 수 있어요.')).toBeVisible();
    expect(screen.getByText('12월 15일 화요일, 12월 17일 목요일')).toBeVisible();
    expect(screen.queryByRole('group', { name: '작업일' })).not.toBeInTheDocument();
    expectDisabled(screen.getByRole('radio', { name: '시급' }));
    expect(screen.getByLabelText(/^설명(\(선택\))?$/)).toBeEnabled();
    expect(screen.getByRole('button', { name: /^사진(\(선택\))?$/ })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(screen.getByRole('button', { name: 'orchard.jpg 삭제' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it('[JOB-01] Given hasActiveApplications가 true인 공고의 수정 화면, When 열기, Then 세부 작업 입력이 비활성이다', async () => {
    enter(editApi({ detail: ok(200, { ...DETAIL, status: 'OPEN', hasActiveApplications: true }) }));
    await loaded();

    expectDisabled(screen.getByLabelText(/^세부 작업(\(선택\))?$/));
  });

  it('[JOB-01] Given 세부 작업이 있는 공고의 수정 화면, When 세부 작업을 비워 [저장], Then PATCH 본문이 workDetail null이다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(
      editApi({ detail: ok(200, { ...DETAIL, workDetail: '사과 수확' }) }),
    );
    await loaded();
    const input = screen.getByLabelText(/^세부 작업(\(선택\))?$/);
    expect(input).toHaveValue('사과 수확');

    await user.clear(input);
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(patchBodies(fetchMock)).toHaveLength(1));
    expect(patchBodies(fetchMock)[0]).toEqual({ workDetail: null });
  });

  it('[JOB-01] Given 세부 작업이 있는 공고의 수정 화면, When 다른 항목만 바꿔 [저장], Then PATCH 본문에 workDetail이 없다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(
      editApi({ detail: ok(200, { ...DETAIL, workDetail: '사과 수확' }) }),
    );
    await loaded();

    await changeTitle(user, '배 수확 일손 구합니다');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(patchBodies(fetchMock)).toHaveLength(1));
    expect(patchBodies(fetchMock)[0]).toEqual({ title: '배 수확 일손 구합니다' });
  });

  it('[JOB-01] Given 좌표가 있는 OPEN 공고의 수정 화면, When 열기, Then 핀이 그 좌표에서 시작하고 제목만 바꾸면 좌표는 PATCH 본문에 없다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    const pin = await screen.findByTestId('kakao-pin');
    expect(pin).toHaveAttribute('data-lat', '36.5');
    expect(pin).toHaveAttribute('data-lng', '128.7');

    await changeTitle(user, '배 수확 일손 구합니다');
    await user.click(screen.getByRole('button', { name: '저장' }));
    await waitFor(() => expect(patchBodies(fetchMock)).toHaveLength(1));
    expect(patchBodies(fetchMock)[0]).toEqual({ title: '배 수확 일손 구합니다' });
  });

  it('[JOB-01] Given 바꾼 내용이 없는 수정 화면, When 렌더하고 제목을 바꿈, Then [저장] 옆에 "바꾼 내용이 없어요."가 보였다가 사라진다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    expect(screen.getByRole('button', { name: '저장' })).toHaveAccessibleDescription(
      '바꾼 내용이 없어요.',
    );
    expect(screen.getByText('바꾼 내용이 없어요.')).toBeVisible();

    await changeTitle(user, '배 수확 일손 구합니다');

    expect(screen.queryByText('바꾼 내용이 없어요.')).toBeNull();
  });

  it('[JOB-01] Given 좌표가 있는 OPEN 공고의 수정 화면, When 핀을 옮겨 [저장], Then PATCH 본문에 latitude·longitude가 함께 있다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    await screen.findByTestId('kakao-pin');

    act(() => fake.dragPin(35.25, 127.5));
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() =>
      expect(patchBodies(fetchMock)).toEqual([{ latitude: 35.25, longitude: 127.5 }]),
    );
  });

  it('[JOB-01] Given 좌표가 없는 옛 공고의 수정 화면, When 제목만 바꿔 [저장], Then 비어 있는 지도로 열리고 요청이 성공하며 본문에 좌표가 없다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(
      editApi({ detail: ok(200, { ...DETAIL, latitude: null, longitude: null }) }),
    );
    await loaded();
    expect(await screen.findByTestId('kakao-map')).toBeVisible();
    expect(screen.queryByTestId('kakao-pin')).toBeNull();

    await changeTitle(user, '배 수확 일손 구합니다');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() =>
      expect(patchBodies(fetchMock)).toEqual([{ title: '배 수확 일손 구합니다' }]),
    );
    expect(currentLocation()).toBe('/my/jobs');
  });

  it('[JOB-01] (E-04) Given hasActiveApplications가 true인 공고의 수정 화면, When 열기, Then 주소 검색 입력과 [검색]이 비활성이고 지도를 눌러도 좌표가 바뀌지 않으며 본문에 좌표가 없다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(
      editApi({ detail: ok(200, { ...DETAIL, status: 'OPEN', hasActiveApplications: true }) }),
    );
    await loaded();
    const pin = await screen.findByTestId('kakao-pin');
    expectDisabled(screen.getByLabelText('주소 검색'));
    expect(screen.getByRole('button', { name: '검색' })).toHaveAttribute('aria-disabled', 'true');

    act(() => fake.clickMap(35, 127));
    await user.clear(screen.getByLabelText(/^설명(\(선택\))?$/));
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(pin).toHaveAttribute('data-lat', '36.5');
    await waitFor(() => expect(patchBodies(fetchMock)).toEqual([{ description: null }]));
  });

  it('[JOB-01] Given title만 바꿈, When [저장], Then PATCH /api/jobs/{id} 본문에 title만 있다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    expect(screen.getByRole('button', { name: '저장' })).toHaveAttribute('aria-disabled', 'true');

    await changeTitle(user, '배 수확 일손 구합니다');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() =>
      expect(patchBodies(fetchMock)).toEqual([{ title: '배 수확 일손 구합니다' }]),
    );
  });

  it('[JOB-01] Given 공고 수정 화면, When 시작 시간만 바꿔 [저장], Then PATCH 본문에 startTime만 있다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    const start = screen.getByLabelText('시작 시간');
    await user.clear(start);
    await user.type(start, '09:30');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(patchBodies(fetchMock)).toEqual([{ startTime: '09:30' }]));
  });

  it('[JOB-01] Given 값이 있던 description을 비움, When [저장], Then PATCH 본문이 description: null이다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await user.clear(screen.getByLabelText(/^설명(\(선택\))?$/));
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(patchBodies(fetchMock)).toEqual([{ description: null }]));
  });

  it('[JOB-01] Given 저장 성공, When [저장], Then /my/jobs로 이동하고 토스트 "저장했어요"다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await changeTitle(user, '배 수확 일손 구합니다');
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText('저장했어요')).toBeVisible();
    expect(currentLocation()).toBe('/my/jobs');
  });

  it('[JOB-01] (E-04) Given workDates를 보내지 않은 저장이 400 INVALID_INPUT이고 fieldErrors에 workDates, When [저장], Then 달력 아래 서버 문구다', async () => {
    const user = setupUser();
    const serverMessage = '작업일 범위를 벗어났습니다. 등록 가능한 날짜를 다시 고르세요.';
    const { fetchMock } = enter(
      editApi({
        patch: failure(400, 'INVALID_INPUT', [{ field: 'workDates', message: serverMessage }]),
      }),
    );
    await loaded();

    await changeTitle(user, '배 수확 일손 구합니다');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() =>
      expect(screen.getByRole('group', { name: '작업일' })).toHaveAccessibleDescription(
        serverMessage,
      ),
    );
    expect(patchBodies(fetchMock)).toEqual([{ title: '배 수확 일손 구합니다' }]);
    expect(currentLocation()).toBe('/jobs/101/edit');
  });

  it("[JOB-01] Given 저장이 409 INVALID_STATE, When [저장], Then 3절 INVALID_STATE 토스트 뒤 ['jobs', 'detail', id]가 무효화된다", async () => {
    const user = setupUser();
    const { fetchMock } = enter(editApi({ patch: failure(409, 'INVALID_STATE') }));
    await loaded();
    const before = count(fetchMock, 'GET /api/jobs/101');

    await changeTitle(user, '배 수확 일손 구합니다');
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText(INVALID_STATE)).toBeVisible();
    await waitFor(() => expect(count(fetchMock, 'GET /api/jobs/101')).toBe(before + 1));
    expect(currentLocation()).toBe('/jobs/101/edit');
  });
});

describe('공고 수정 /jobs/:id/edit 진행 중 지원 여부별 수정 (E-04)', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  const OPEN_IDLE = {
    ...DETAIL,
    status: 'OPEN',
    hasActiveApplications: false,
  } satisfies components['schemas']['JobDetail'];

  it('[JOB-01] Given status OPEN, hasActiveApplications false, When [저장], Then 확인 모달 없이 PATCH를 보낸다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(editApi({ detail: ok(200, OPEN_IDLE) }));
    await loaded();

    await changeTitle(user, '배 수확 일손 구합니다');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() =>
      expect(patchBodies(fetchMock)).toEqual([{ title: '배 수확 일손 구합니다' }]),
    );
    expect(queryAnyDialog()).not.toBeInTheDocument();
  });

  it('[JOB-02] Given status OPEN, hasActiveApplications false, When 사진 추가와 [x] 삭제, Then 확인 모달 없이 바로 요청한다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(editApi({ detail: ok(200, OPEN_IDLE) }));
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('road.png'),
    ]);
    await waitFor(() => expect(count(fetchMock, 'POST /api/jobs/101/files')).toBe(1));
    expect(queryAnyDialog()).not.toBeInTheDocument();

    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'orchard.jpg 삭제' })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );
    await user.click(screen.getByRole('button', { name: 'orchard.jpg 삭제' }));
    await waitFor(() => expect(count(fetchMock, 'DELETE /api/jobs/101/files/55')).toBe(1));
    expect(queryAnyDialog()).not.toBeInTheDocument();
  });

  const OPEN_ACTIVE = {
    ...DETAIL,
    status: 'OPEN',
    hasActiveApplications: true,
  } satisfies components['schemas']['JobDetail'];

  it('[JOB-01] (E-04) Given OPEN, hasActiveApplications false에서 title을 바꾼 저장이 409 INVALID_STATE이고 다시 받은 상세가 제한 상태, When 설명만 고쳐 다시 [저장], Then 폼이 다시 받은 상세로 채워지고 PATCH 본문에 description만 있다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(
      editApi({
        detail: inOrder(ok(200, OPEN_IDLE), ok(200, OPEN_ACTIVE)),
        patch: inOrder(failure(409, 'INVALID_STATE'), ok(200, OPEN_ACTIVE)),
      }),
    );
    await loaded();

    await changeTitle(user, '배 수확 일손 구합니다');
    await user.click(screen.getByRole('button', { name: '저장' }));
    expect(await screen.findByText(INVALID_STATE)).toBeVisible();

    await waitFor(() => expectDisabled(screen.getByLabelText('제목')));
    expect(screen.getByLabelText('제목')).toHaveValue(DETAIL.title);
    await user.type(screen.getByLabelText(/^설명(\(선택\))?$/), ' 추가');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(patchBodies(fetchMock)).toHaveLength(2));
    expect(patchBodies(fetchMock)[1]).toEqual({ description: '점심 제공 추가' });
  });

  it('[JOB-01] (E-04) Given title을 바꾼 뒤 사진 추가로 다시 받은 상세가 제한 상태, When 설명을 고쳐 [저장], Then 비활성인 title은 PATCH 본문에 없다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(
      editApi({ detail: inOrder(ok(200, OPEN_IDLE), ok(200, OPEN_ACTIVE)) }),
    );
    await loaded();

    await changeTitle(user, '배 수확 일손 구합니다');
    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('road.png'),
    ]);
    await waitFor(() => expectDisabled(screen.getByLabelText('제목')));
    await waitFor(() =>
      expect(screen.getByRole('button', { name: /^사진(\(선택\))?$/ })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );

    await user.type(screen.getByLabelText(/^설명(\(선택\))?$/), ' 추가');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(() => expect(patchBodies(fetchMock)).toHaveLength(1));
    expect(patchBodies(fetchMock)[0]).toEqual({ description: '점심 제공 추가' });
  });
});

describe('공고 수정 /jobs/:id/edit 사진', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[JOB-02] Given 사진 선택, When 업로드 성공, Then 화면에 머물고 상세를 새로고침한다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    const before = count(fetchMock, 'GET /api/jobs/101');

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('road.png'),
    ]);

    await waitFor(() => expect(count(fetchMock, 'GET /api/jobs/101')).toBe(before + 1));
    expect(count(fetchMock, 'POST /api/jobs/101/files')).toBe(1);
    expect(currentLocation()).toBe('/jobs/101/edit');
  });

  it('[JOB-02] Given 창으로 돌아와 상세를 다시 받는 중, When 고른 사진이 도착, Then 그 사진을 올린다', async () => {
    const user = setupUser();
    let release: () => void = () => {};
    const held = new Promise<Response>((resolve) => {
      release = () => resolve(json(200, DETAIL));
    });
    const { fetchMock } = enter(editApi({ detail: inOrder(ok(200, DETAIL), () => held) }));
    await loaded();
    const detailGets = () =>
      requestsOf(fetchMock).filter((request) => request === 'GET /api/jobs/101').length;
    const before = detailGets();

    try {
      act(() => {
        focusManager.setFocused(false);
        focusManager.setFocused(true);
      });
      await waitFor(() => expect(detailGets()).toBe(before + 1));

      await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
        photo('a.jpg'),
      ]);

      await waitFor(() => expect(requestsOf(fetchMock)).toContain('POST /api/jobs/101/files'));
    } finally {
      release();
      focusManager.setFocused(undefined);
    }
  });

  it('[JOB-02] Given 사진 [x], When 삭제 성공, Then DELETE /api/jobs/{id}/files/{fileId} 뒤 화면에 머물고 상세를 새로고침한다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();
    const before = count(fetchMock, 'GET /api/jobs/101');

    await user.click(screen.getByRole('button', { name: 'orchard.jpg 삭제' }));

    await waitFor(() => expect(count(fetchMock, 'GET /api/jobs/101')).toBe(before + 1));
    const requests = requestsOf(fetchMock);
    expect(requests.lastIndexOf('GET /api/jobs/101')).toBeGreaterThan(
      requests.indexOf('DELETE /api/jobs/101/files/55'),
    );
    expect(currentLocation()).toBe('/jobs/101/edit');
  });

  it('[JOB-02] Given 입력을 고친 뒤 사진 추가 성공, When 상세 다시 조회가 500, Then 폼과 고친 입력이 그대로 남는다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(
      editApi({ detail: inOrder(ok(200, DETAIL), failure(500, 'INTERNAL_ERROR')) }),
    );
    await loaded();
    const before = count(fetchMock, 'GET /api/jobs/101');

    await user.type(screen.getByLabelText(/^설명(\(선택\))?$/), ' 추가');
    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('road.png'),
    ]);
    await waitFor(() => expect(count(fetchMock, 'GET /api/jobs/101')).toBe(before + 2), {
      timeout: 4000,
    });

    await waitFor(() =>
      expect(screen.getByRole('button', { name: /^사진(\(선택\))?$/ })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );
    expect(screen.getByLabelText(/^설명(\(선택\))?$/)).toHaveValue('점심 제공 추가');
    expect(screen.getByRole('button', { name: '저장' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it('[JOB-02] Given 사진 추가 성공, When 상세 다시 조회가 404, Then "공고를 찾을 수 없어요." 화면으로 바뀐다', async () => {
    const user = setupUser();
    enter(editApi({ detail: inOrder(ok(200, DETAIL), failure(404, 'NOT_FOUND')) }));
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('road.png'),
    ]);

    expect(await screen.findByRole('heading', { name: '공고를 찾을 수 없어요.' })).toBeVisible();
    expect(screen.queryByRole('form', { name: '공고 수정' })).not.toBeInTheDocument();
  });

  it('(ID 없음) Given 제목을 바꾼 상태, When [취소], Then "수정을 그만할까요?" 창이 뜬다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    await changeTitle(user, '배 수확 일손 구합니다');

    await user.click(screen.getByRole('button', { name: '취소' }));

    expect(await screen.findByRole('alertdialog', { name: '수정을 그만할까요?' })).toBeVisible();
  });

  it('[JOB-02] Given 입력을 바꿔 [저장]이 활성, When 사진을 올리는 중, Then [저장]이 비활성이다', async () => {
    const user = setupUser();
    enter(editApi({ upload: () => new Promise<Response>(() => {}) }));
    await loaded();
    await changeTitle(user, '배 수확 일손 구합니다');
    expect(screen.getByRole('button', { name: '저장' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('road.png'),
    ]);

    await waitFor(() =>
      expect(screen.getByRole('button', { name: /^사진(\(선택\))?$/ })).toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );
    expect(screen.getByRole('button', { name: '저장' })).toHaveAttribute('aria-disabled', 'true');
    expect(screen.getByRole('button', { name: 'orchard.jpg 삭제' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it('[JOB-02] Given 사진 2장 중 첫 업로드가 500, When 업로드, Then 토스트가 한 번 보이고 남은 파일은 올리지 않는다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(editApi({ upload: failure(500, 'INTERNAL_ERROR') }));
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('a.jpg'),
      photo('b.png'),
    ]);
    await waitFor(() => expect(screen.queryAllByText(GENERIC).length).toBeGreaterThan(0));
    await waitFor(() =>
      expect(screen.getByRole('button', { name: /^사진(\(선택\))?$/ })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );

    expect(count(fetchMock, 'POST /api/jobs/101/files')).toBe(1);
    expect(screen.getAllByText(GENERIC)).toHaveLength(1);
  });

  it('[JOB-02] Given 사진 2장 중 첫 업로드가 409 PHOTO_QUOTA, When 업로드, Then 3절 PHOTO_QUOTA 토스트가 한 번 보이고 남은 파일은 올리지 않는다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(editApi({ upload: failure(409, 'PHOTO_QUOTA') }));
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('a.jpg'),
      photo('b.png'),
    ]);
    await waitFor(() => expect(screen.queryAllByText(PHOTO_QUOTA).length).toBeGreaterThan(0));
    await waitFor(() =>
      expect(screen.getByRole('button', { name: /^사진(\(선택\))?$/ })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );

    expect(count(fetchMock, 'POST /api/jobs/101/files')).toBe(1);
    expect(screen.getAllByText(PHOTO_QUOTA)).toHaveLength(1);
  });

  it('[JOB-02] Given 사진 2장 중 첫 업로드가 429 TOO_MANY_UPLOADS, When 업로드, Then 3절 TOO_MANY_UPLOADS 토스트가 한 번 보이고 남은 파일은 올리지 않는다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(editApi({ upload: failure(429, 'TOO_MANY_UPLOADS') }));
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('a.jpg'),
      photo('b.png'),
    ]);
    await waitFor(() => expect(screen.queryAllByText(TOO_MANY_UPLOADS).length).toBeGreaterThan(0));
    await waitFor(() =>
      expect(screen.getByRole('button', { name: /^사진(\(선택\))?$/ })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );

    expect(count(fetchMock, 'POST /api/jobs/101/files')).toBe(1);
    expect(screen.getAllByText(TOO_MANY_UPLOADS)).toHaveLength(1);
  });

  it('[JOB-02] Given 사진 업로드가 400 FILE_INVALID, When 업로드, Then 그 파일 항목에 3절 FILE_INVALID 문구가 보이고 나머지 파일은 그대로다', async () => {
    const user = setupUser();
    enter(editApi({ upload: failure(400, 'FILE_INVALID') }));
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('road.png'),
    ]);

    await waitFor(() => expect(fileItem('road.png')).toHaveTextContent(FILE_INVALID));
    expect(fileItem('orchard.jpg')).not.toHaveTextContent('올리지 못한 사진이에요.');
  });

  it('[JOB-02] Given 사진 업로드가 413 PAYLOAD_TOO_LARGE, When 업로드, Then 그 파일 항목에 3절 PAYLOAD_TOO_LARGE 문구가 보인다', async () => {
    const user = setupUser();
    enter(editApi({ upload: failure(413, 'PAYLOAD_TOO_LARGE') }));
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(\(선택\))?$/, { selector: 'input' }), [
      photo('road.png'),
    ]);

    await waitFor(() => expect(fileItem('road.png')).toHaveTextContent(PAYLOAD_TOO_LARGE));
    expect(fileItem('orchard.jpg')).toBeVisible();
  });
});
