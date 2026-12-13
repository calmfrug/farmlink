import { screen, waitFor, within } from '@testing-library/react';
import userEvent, { type UserEvent } from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  currentLocation,
  json,
  renderAt,
  requestsOf,
  urlOf,
  type ApiHandler,
} from '../../testing/session';
import { dateButton } from '../../testing/calendar';

const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';
const END_TIME = '종료 시간은 시작 시간보다 늦어야 합니다.';
const PENDING_TOAST = '공고를 등록했어요. 관리자 승인 후 검색에 보여요.';
const PHOTO_FAILED_TOAST = '사진 1장을 올리지 못했어요. 수정 화면에서 다시 올려 주세요.';

const CODES: Record<string, { code: string; codeName: string }[]> = {
  '/api/codes/REGION': [{ code: '47', codeName: '경북' }],
  '/api/codes/CROP': [{ code: 'APPLE', codeName: '사과' }],
  '/api/codes/WORK_TYPE': [{ code: 'HARVEST', codeName: '수확' }],
};

const CREATED = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  regionCode: '47',
  regionName: '경북',
  cropCode: 'APPLE',
  cropName: '사과',
  workTypeCode: 'HARVEST',
  workTypeName: '수확',
  firstWorkDate: '2026-12-15',
  lastWorkDate: '2026-12-17',
  workDayCount: 2,
  dailyWage: 120000,
  headcount: 3,
  remainingHeadcount: 3,
  status: 'PENDING',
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
  endTime: '17:00',
  description: '점심 제공',
  workDates: ['2026-12-15', '2026-12-17'],
  files: [],
  poster: { id: 1, name: '김농부', gradeCode: 'SPROUT', avgRating: null, completedCount: 0 },
  rejectReason: null,
  cancelReason: null,
  myApplication: null,
  hasActiveApplications: false,
};

type Answer = () => Response | Promise<Response>;

const ok =
  (status: number, body: unknown): Answer =>
  () =>
    json(status, body);

function failure(status: number, code: string, fieldErrors: unknown[] = []): Answer {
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
      const answer = uploads[uploadIndex] ?? ok(201, { id: 900 + uploadIndex });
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
  await screen.findByRole('option', { name: '경북' });
  await screen.findByRole('option', { name: '사과' });
  await screen.findByRole('option', { name: '수확' });
}

async function fillAllButDates(user: UserEvent): Promise<void> {
  await user.type(screen.getByLabelText('제목'), CREATED.title);
  await user.selectOptions(screen.getByLabelText('지역'), '47');
  await user.selectOptions(screen.getByLabelText('작물'), 'APPLE');
  await user.selectOptions(screen.getByLabelText('작업 종류'), 'HARVEST');
  await user.type(screen.getByLabelText('주소'), CREATED.address);
  await user.type(screen.getByLabelText('시작 시간'), '08:00');
  await user.type(screen.getByLabelText('종료 시간'), '17:00');
  await user.type(screen.getByLabelText('모집 인원'), '3');
  await user.type(screen.getByLabelText('일당'), '120000');
  await user.type(screen.getByLabelText(/^설명(선택)?$/), '점심 제공');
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

describe('공고 등록 /jobs/new', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[JOB-01] Given 등록 화면, When 4.6 입력을 모두 채우고 [등록 요청], Then POST /api/jobs 본문에 4.6 입력 필드가 있고 workDates는 선택한 날짜 배열이다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    await waitFor(() => expect(createBodies(fetchMock)).toHaveLength(1));
    expect(createBodies(fetchMock)[0]).toEqual({
      title: CREATED.title,
      regionCode: '47',
      cropCode: 'APPLE',
      workTypeCode: 'HARVEST',
      address: CREATED.address,
      workDates: ['2026-12-15', '2026-12-17'],
      startTime: '08:00',
      endTime: '17:00',
      headcount: 3,
      dailyWage: 120000,
      description: '점심 제공',
    });
  });

  it('[JOB-01] Given 응답 status PENDING이고 사진 없음, When 등록 성공, Then /my/jobs로 이동하고 토스트 "공고를 등록했어요. 관리자 승인 후 검색에 보여요."다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    expect(await screen.findByText(PENDING_TOAST)).toBeVisible();
    expect(currentLocation()).toBe('/my/jobs');
  });

  it('[JOB-01] Given 응답 status OPEN, When 등록 성공, Then 토스트 "공고를 등록했어요."다', async () => {
    const user = setupUser();
    enter(newJobApi({ create: ok(201, { ...CREATED, status: 'OPEN' }) }));
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    expect(await screen.findByText('공고를 등록했어요.')).toBeVisible();
    expect(screen.queryByText(PENDING_TOAST)).not.toBeInTheDocument();
    expect(currentLocation()).toBe('/my/jobs');
  });

  it('[JOB-01] Given 필수 입력이 비어 있음, When [등록 요청], Then 요청하지 않고 필드 아래 필수 문구가 보이고 첫 오류 필드에 포커스가 간다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    for (const label of [
      '제목',
      '지역',
      '작물',
      '작업 종류',
      '주소',
      '시작 시간',
      '종료 시간',
      '모집 인원',
      '일당',
    ]) {
      expect(screen.getByLabelText(label)).toHaveAccessibleDescription(REQUIRED);
    }
    expect(screen.getByLabelText('제목')).toHaveFocus();
    expect(createBodies(fetchMock)).toHaveLength(0);
  });

  it('[JOB-01] (E-08) Given 작업일 0개, When [등록 요청], Then 달력 아래 "작업일을 1일 이상 고르세요."다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await fillAllButDates(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    expect(calendar()).toHaveAccessibleDescription('작업일을 1일 이상 고르세요.');
    expect(createBodies(fetchMock)).toHaveLength(0);
  });

  it('[JOB-01] (E-08) Given 작업일만 비어 있음, When [등록 요청], Then 달력 묶음에 포커스가 간다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await fillAllButDates(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    expect(calendar()).toHaveAccessibleDescription('작업일을 1일 이상 고르세요.');
    expect(calendar()).toHaveFocus();
  });

  it('[JOB-01] Given 설명만 길이 한도를 넘음, When [등록 요청], Then 설명에 포커스가 간다', async () => {
    const user = setupUser();
    const { fetchMock } = enter();
    await loaded();

    await fillAll(user);
    await user.clear(screen.getByLabelText(/^설명(선택)?$/));
    await user.click(screen.getByLabelText(/^설명(선택)?$/));
    await user.paste('가'.repeat(2001));
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    expect(screen.getByLabelText(/^설명(선택)?$/)).toHaveAccessibleDescription(
      '설명은 2,000자 이하로 입력하세요.',
    );
    expect(createBodies(fetchMock)).toHaveLength(0);
    expect(screen.getByLabelText(/^설명(선택)?$/)).toHaveFocus();
  });

  it('[JOB-01] Given 등록이 400 INVALID_INPUT이고 fieldErrors에 workDates, When [등록 요청], Then 달력 아래 서버 문구가 보이고 입력값이 유지된다', async () => {
    const user = setupUser();
    const serverMessage = '작업일 범위를 벗어났습니다. 등록 가능한 날짜를 다시 고르세요.';
    enter(
      newJobApi({
        create: failure(400, 'INVALID_INPUT', [{ field: 'workDates', message: serverMessage }]),
      }),
    );
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    await waitFor(() => expect(calendar()).toHaveAccessibleDescription(serverMessage));
    expect(screen.getByLabelText('제목')).toHaveValue(CREATED.title);
    expect(dateButton('2026-12-15')).toHaveAttribute('data-selected', '');
    expect(currentLocation()).toBe('/jobs/new');
  });

  it('[JOB-01] Given 등록이 400 INVALID_INPUT이고 화면에 없는 field, When [등록 요청], Then 폼 상단 오류 박스 "입력값을 확인해 주세요."다', async () => {
    const user = setupUser();
    enter(
      newJobApi({
        create: failure(400, 'INVALID_INPUT', [{ field: 'unknown', message: '서버 문구' }]),
      }),
    );
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('입력값을 확인해 주세요.');
    expect(screen.queryByText('서버 문구')).not.toBeInTheDocument();
  });

  it('[JOB-01] Given 종료 시간 오류가 보임, When 시작 시간을 종료 시간보다 이르게 바꿈, Then 종료 시간 오류가 사라진다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    const start = screen.getByLabelText('시작 시간');
    const end = screen.getByLabelText('종료 시간');

    await user.type(start, '09:00');
    await user.type(end, '08:00');
    await user.tab();
    expect(end).toHaveAccessibleDescription(END_TIME);

    await user.clear(start);
    await user.type(start, '07:00');

    expect(end).not.toHaveAccessibleDescription(END_TIME);
  });

  it('[JOB-01] Given 종료 시간이 입력되어 있고 오류 없음, When 시작 시간을 종료 시간보다 늦게 바꿈, Then 종료 시간 오류가 보인다', async () => {
    const user = setupUser();
    enter();
    await loaded();
    const start = screen.getByLabelText('시작 시간');
    const end = screen.getByLabelText('종료 시간');

    await user.type(start, '07:00');
    await user.type(end, '08:00');
    await user.tab();
    expect(end).not.toHaveAccessibleDescription(END_TIME);

    await user.clear(start);
    await user.type(start, '09:00');

    expect(end).toHaveAccessibleDescription(END_TIME);
  });

  it('[JOB-01] Given 입력을 모두 채움, When [등록 요청]이 진행 중, Then [등록 요청]과 [취소]가 비활성이다', async () => {
    const user = setupUser();
    enter(newJobApi({ create: () => new Promise<Response>(() => {}) }));
    await loaded();

    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    await waitFor(() => expect(screen.getByRole('button', { name: '등록 요청' })).toBeDisabled());
    expect(screen.getByRole('button', { name: '취소' })).toBeDisabled();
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

    await user.upload(screen.getByLabelText(/^사진(선택)?$/), [
      photo('farm.gif'),
      photo('orchard.jpg'),
    ]);

    expect(fileItem('farm.gif')).toHaveTextContent(
      'jpg, jpeg, png 파일을 고르세요(확장자 대소문자 무관).',
    );
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    await waitFor(() => expect(currentLocation()).toBe('/my/jobs'));
    expect(uploadedNames(fetchMock)).toEqual(['orchard.jpg']);
  });

  it('[JOB-02] Given 파일당 크기(PRD 6절)를 넘는 파일 선택, When 선택, Then 5절 크기 문구가 그 항목에 보인다', async () => {
    const user = setupUser();
    enter();
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(선택)?$/), [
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
      screen.getByLabelText(/^사진(선택)?$/),
      ['1.jpg', '2.jpg', '3.jpg', '4.jpg', '5.jpg', '6.jpg'].map((name) => photo(name)),
    );

    expect(fileItem('6.jpg')).toHaveTextContent('사진은 공고당 5장까지입니다.');
    expect(fileItem('5.jpg')).not.toHaveTextContent('사진은 공고당');
  });

  it('[JOB-02] Given 사진 2장과 등록 성공, When 업로드, Then POST /api/jobs/{id}/files를 한 장씩 차례로 2번 부르고 모두 성공하면 /my/jobs로 이동한다', async () => {
    const user = setupUser();
    let releaseFirst: () => void = () => {};
    const firstHeld = new Promise<Response>((resolve) => {
      releaseFirst = () => resolve(json(201, { id: 900 }));
    });
    const { fetchMock } = enter(newJobApi({ uploads: [() => firstHeld] }));
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(선택)?$/), [photo('a.jpg'), photo('b.png')]);
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    await waitFor(() => expect(uploadedNames(fetchMock)).toEqual(['a.jpg']));
    expect(currentLocation()).toBe('/jobs/new');
    releaseFirst();

    await waitFor(() => expect(currentLocation()).toBe('/my/jobs'));
    expect(uploadedNames(fetchMock)).toEqual(['a.jpg', 'b.png']);
    expect(screen.getByText(PENDING_TOAST)).toBeVisible();
  });

  it('[JOB-02] Given 사진 2장 중 두 번째가 400 FILE_INVALID, When 업로드, Then 첫 사진은 그대로 두고 토스트 "사진 1장을 올리지 못했어요. 수정 화면에서 다시 올려 주세요." 뒤 /jobs/:id/edit로 이동한다', async () => {
    const user = setupUser();
    const { fetchMock } = enter(
      newJobApi({ uploads: [ok(201, { id: 900 }), failure(400, 'FILE_INVALID')] }),
    );
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(선택)?$/), [photo('a.jpg'), photo('b.png')]);
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    expect(await screen.findByText(PHOTO_FAILED_TOAST)).toBeVisible();
    expect(currentLocation()).toBe('/jobs/101/edit');
    expect(requestsOf(fetchMock).filter((request) => request.startsWith('DELETE'))).toEqual([]);
    expect(uploadedNames(fetchMock)).toEqual(['a.jpg', 'b.png']);
  });

  it('[JOB-02] Given 사진 업로드가 413 PAYLOAD_TOO_LARGE, When 업로드, Then 실패 수에 포함되어 같은 토스트와 이동이다', async () => {
    const user = setupUser();
    enter(newJobApi({ uploads: [failure(413, 'PAYLOAD_TOO_LARGE')] }));
    await loaded();

    await user.upload(screen.getByLabelText(/^사진(선택)?$/), [photo('a.jpg'), photo('b.png')]);
    await fillAll(user);
    await user.click(screen.getByRole('button', { name: '등록 요청' }));

    expect(await screen.findByText(PHOTO_FAILED_TOAST)).toBeVisible();
    expect(currentLocation()).toBe('/jobs/101/edit');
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

    await user.upload(screen.getByLabelText(/^사진(선택)?$/), [photo('a.jpg'), photo('b.png')]);
    await user.click(screen.getByRole('button', { name: 'a.jpg 삭제' }));

    const list = screen.getByRole('list', { name: '사진 목록' });
    expect(within(list).getAllByRole('listitem')).toHaveLength(1);
    expect(within(list).getByText('b.png')).toBeVisible();
  });
});
