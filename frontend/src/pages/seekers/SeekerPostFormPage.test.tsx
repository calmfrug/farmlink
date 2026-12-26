import { cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import userEvent, { type UserEvent } from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  type ResponseBody,
  currentLocation,
  expireSession,
  json,
  renderAt,
  urlOf,
  type ApiHandler,
} from '../../testing/session';
import { dateButton } from '../../testing/calendar';
import type { components } from '../../api/schema';
import { codeItem } from '../../testing/codes';

const CODES: Record<string, components['schemas']['CodeItem'][]> = {
  '/api/codes/REGION': [codeItem('REGION', '47', '경북'), codeItem('REGION', '48', '경남')],
  '/api/codes/WORK_TYPE': [codeItem('WORK_TYPE', 'HARVEST', '수확')],
};

const DETAIL = {
  id: 7,
  title: '주말 사과 수확 가능합니다',
  regionCode: '47',
  regionName: '경북',
  workTypeCode: 'HARVEST',
  workTypeName: '수확',
  desiredWage: 120000,
  desiredWageType: 'DAILY',
  availableDates: ['2026-12-15', '2026-12-17'],
  availableDayCount: 2,
  firstAvailableDate: '2026-12-15',
  lastAvailableDate: '2026-12-17',
  createdAt: '2026-12-10T12:00:00+09:00',
  intro: '성실하게 일합니다',
  mine: true,
  offerable: false,
  inProgress: true,
  status: 'OPEN',
  seeker: {
    id: 1,
    name: '김농부',
    gradeCode: 'SPROUT',
    avgRating: null,
    completedCount: 0,
    noShowCount90d: 0,
  },
} satisfies components['schemas']['SeekerPostDetail'];

const WAGE_MESSAGE = '희망 일당은 10,000~1,000,000원 사이에서 1,000원 단위로 입력해 주세요.';
const HOURLY_WAGE_MESSAGE = '희망 시급은 5,000~100,000원 사이에서 10원 단위로 입력해 주세요.';
const INTRO_MESSAGE = '소개는 1,000자 이하로 입력해 주세요.';
const DUPLICATE_MESSAGE = '이미 진행 중인 구직 글이 있어요.';

type Answer = () => Response | Promise<Response>;
type Sent = { method: string; url: string; body: unknown };

const ok =
  (status: number, body: ResponseBody): Answer =>
  () =>
    json(status, body);

function formApi({
  detail = ok(200, DETAIL),
  create = ok(201, DETAIL),
  patch = ok(200, DETAIL),
}: { detail?: Answer; create?: Answer; patch?: Answer } = {}): ApiHandler {
  return ({ method, url }) => {
    const codes = CODES[url];
    if (method === 'GET' && codes !== undefined) {
      return Promise.resolve(json(200, codes));
    }
    if (method === 'GET' && url === '/api/seeker-posts/7') {
      return Promise.resolve(detail());
    }
    if (method === 'POST' && url === '/api/seeker-posts') {
      return Promise.resolve(create());
    }
    if (method === 'PATCH' && url === '/api/seeker-posts/7') {
      return Promise.resolve(patch());
    }
    return undefined;
  };
}

function enter(path = '/seekers/new', handle: ApiHandler = formApi()) {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

function sentOf(fetchMock: ReturnType<typeof enter>['fetchMock'], method: string): Sent[] {
  return fetchMock.mock.calls
    .filter(
      ([input, init]) =>
        /^\/api\/seeker-posts(\/7)?$/.test(urlOf(input)) && init?.method === method,
    )
    .map(([input, init]): Sent => {
      const body: unknown = typeof init?.body === 'string' ? JSON.parse(init.body) : undefined;
      return { method, url: urlOf(input), body };
    });
}

async function loaded(): Promise<void> {
  await screen.findByRole('combobox', { name: '지역' });
  await screen.findByRole('combobox', { name: /^작업 종류/ });
}

async function choose(user: UserEvent, field: string | RegExp, option: string): Promise<void> {
  await user.click(screen.getByRole('combobox', { name: field }));
  await user.click(await screen.findByRole('option', { name: option }));
}

async function fillRequired(user: UserEvent): Promise<void> {
  await user.type(screen.getByLabelText('제목'), '주말 사과 수확 가능합니다');
  await choose(user, '지역', '경북');
  await user.type(screen.getByLabelText('희망 일당(원)'), '120000');
  await user.click(dateButton('2026-12-15'));
  await user.click(dateButton('2026-12-17'));
}

describe('구직 글 세션 만료', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    sessionStorage.clear();
  });

  it('[SEK-01] Given 구직 글을 쓰다 401, When 같은 회원이 쓰기 화면을 다시 엶, Then 입력과 날짜, 안내가 보인다', async () => {
    const user = userEvent.setup();
    const first = enter();
    await loaded();
    await fillRequired(user);
    await expireSession(first);

    enter();
    await loaded();

    expect(screen.getByLabelText('제목')).toHaveValue('주말 사과 수확 가능합니다');
    expect(screen.getByRole('combobox', { name: '지역' })).toHaveTextContent('경북');
    expect(screen.getByLabelText('희망 일당(원)')).toHaveValue('120,000');
    expect(screen.getByText('고른 날짜 2일')).toBeVisible();
    expect(screen.getByText('로그아웃되기 전에 쓰던 내용을 불러왔어요.')).toBeVisible();
  });

  it('[SEK-01] Given 구직 글을 고치다 401, When 쓰기 화면과 수정 화면을 차례로 엶, Then 쓰기 화면은 비어 있고 수정 화면에만 고치던 값이 보인다', async () => {
    const user = userEvent.setup();
    const first = enter('/seekers/7/edit');
    await loaded();
    await user.type(screen.getByLabelText('제목'), ' 고침');
    await expireSession(first);

    enter();
    await loaded();
    expect(screen.getByLabelText('제목')).toHaveValue('');
    cleanup();

    enter('/seekers/7/edit');
    await loaded();
    expect(screen.getByLabelText('제목')).toHaveValue(`${DETAIL.title} 고침`);
  });
});

describe('구직 글 쓰기 /seekers/new', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[SEK-01] Given 쓰기 화면, When 엶, Then 달력 카드에 제목 "일할 수 있는 날"이 보인다', async () => {
    enter();

    expect(await screen.findByRole('heading', { name: '일할 수 있는 날' })).toBeVisible();
  });

  it('[SEK-01] Given 쓰기 화면, When 제목·지역·희망 일당·날짜를 넣고 [올리기], Then POST /api/seeker-posts 본문에 입력한 필드만 있고 intro를 비우면 넣지 않으며, 성공하면 /my/seeker-posts로 이동하고 토스트 "구직 글을 올렸어요"다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter();
    await loaded();

    await fillRequired(user);
    await user.click(screen.getByRole('button', { name: '올리기' }));

    expect(await screen.findByText('구직 글을 올렸어요')).toBeVisible();
    expect(currentLocation()).toBe('/my/seeker-posts');
    expect(sentOf(fetchMock, 'POST')[0]?.body).toEqual({
      title: '주말 사과 수확 가능합니다',
      regionCode: '47',
      desiredWageType: 'DAILY',
      desiredWage: 120000,
      availableDates: ['2026-12-15', '2026-12-17'],
    });
  });

  it('[SEK-01] Given 희망 시급 12,000원, When 구직 글 등록, Then 요청에 HOURLY와 12000이 있다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter();
    await loaded();

    await fillRequired(user);
    await user.click(screen.getByRole('radio', { name: '시급' }));
    expect(screen.getByLabelText('희망 시급(원)')).toHaveValue('');
    await user.type(screen.getByLabelText('희망 시급(원)'), '12000');
    await user.click(screen.getByRole('button', { name: '올리기' }));

    await waitFor(() => expect(sentOf(fetchMock, 'POST')).toHaveLength(1));
    expect(sentOf(fetchMock, 'POST')[0]?.body).toMatchObject({
      desiredWageType: 'HOURLY',
      desiredWage: 12000,
    });
  });

  it('[SEK-01] Given 희망 시급 12,055원, When blur, Then 시급 문구가 그 필드 아래에 보인다', async () => {
    const user = userEvent.setup();
    enter();
    await loaded();

    await user.click(screen.getByRole('radio', { name: '시급' }));
    await user.type(screen.getByLabelText('희망 시급(원)'), '12055');
    await user.tab();

    expect(screen.getByLabelText('희망 시급(원)')).toHaveAccessibleDescription(HOURLY_WAGE_MESSAGE);
  });

  it.each(['150,000', ' 150 000 '])(
    '[SEK-01] Given 희망 일당에 "%s", When [올리기], Then 쉼표와 공백을 지운 150000을 보낸다',
    async (wage) => {
      const user = userEvent.setup();
      const { fetchMock } = enter();
      await loaded();

      await fillRequired(user);
      await user.clear(screen.getByLabelText('희망 일당(원)'));
      await user.type(screen.getByLabelText('희망 일당(원)'), wage);
      await user.click(screen.getByRole('button', { name: '올리기' }));

      await waitFor(() => expect(sentOf(fetchMock, 'POST')).toHaveLength(1));
      expect(sentOf(fetchMock, 'POST')[0]?.body).toMatchObject({ desiredWage: 150000 });
    },
  );

  it('(ID 없음) Given 값을 넣은 쓰기 화면, When [취소], Then "작성을 그만할까요?"가 뜨고 [나가기]는 /my/seeker-posts로 간다', async () => {
    const user = userEvent.setup();
    enter();
    await loaded();

    await user.type(screen.getByLabelText('제목'), '사과');
    await user.click(screen.getByRole('button', { name: '취소' }));
    expect(screen.getByRole('alertdialog', { name: '작성을 그만할까요?' })).toBeVisible();
    await user.click(screen.getByRole('button', { name: '나가기' }));

    expect(currentLocation()).toBe('/my/seeker-posts');
  });

  it('[SEK-01] Given 작업 종류 "작업 무관", When 올리기, Then workTypeCode를 보내지 않는다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter();
    await loaded();

    await fillRequired(user);
    await choose(user, /^작업 종류/, '수확');
    await choose(user, /^작업 종류/, '작업 무관');
    await user.click(screen.getByRole('button', { name: '올리기' }));

    await waitFor(() => expect(sentOf(fetchMock, 'POST')).toHaveLength(1));
    expect(sentOf(fetchMock, 'POST')[0]?.body).not.toHaveProperty('workTypeCode');
  });

  it('[SEK-01] Given desiredWage 10,500, intro 1001자, When blur, Then SCREENS 5절 문구가 그 필드 아래에 보인다', async () => {
    const user = userEvent.setup();
    enter();
    await loaded();

    await user.type(screen.getByLabelText('희망 일당(원)'), '10500');
    await user.tab();
    await user.click(screen.getByLabelText(/^소개(\(선택\))?$/));
    fireEvent.change(screen.getByLabelText(/^소개(\(선택\))?$/), {
      target: { value: '가'.repeat(1001) },
    });
    await user.tab();

    expect(screen.getByLabelText('희망 일당(원)')).toHaveAccessibleDescription(WAGE_MESSAGE);
    expect(screen.getByLabelText(/^소개(\(선택\))?$/)).toHaveAccessibleDescription(INTRO_MESSAGE);
  });

  it('[SEK-01] Given 날짜를 최대 개수만큼 고름, When 달력 확인, Then 남은 날짜가 비활성이다', async () => {
    const user = userEvent.setup();
    enter();
    await loaded();

    for (let day = 13; day <= 26; day += 1) {
      await user.click(dateButton(`2026-12-${day}`));
    }

    expect(dateButton('2026-12-27')).toHaveAttribute('aria-disabled', 'true');
    expect(dateButton('2026-12-26')).not.toHaveAttribute('aria-disabled');
  });

  it('[SEK-01] Given 서버 409 DUPLICATE, When 올리기, Then 폼 위에 서버 message와 [내 구직 글 보기] 링크가 보인다', async () => {
    const user = userEvent.setup();
    enter(
      '/seekers/new',
      formApi({
        create: ok(409, { code: 'DUPLICATE', message: DUPLICATE_MESSAGE, fieldErrors: [] }),
      }),
    );
    await loaded();

    await fillRequired(user);
    await user.click(screen.getByRole('button', { name: '올리기' }));

    const message = await screen.findByText(DUPLICATE_MESSAGE);
    expect(message.closest('[role="alert"]')).not.toBeNull();
    expect(screen.getByRole('link', { name: '내 구직 글 보기' })).toHaveAttribute(
      'href',
      '/my/seeker-posts',
    );
  });
});

describe('구직 글 수정 /seekers/:id/edit', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[SEK-01] Given 지난 날짜와 오늘이 섞인 글, When 날짜를 하나 더 골라 저장, Then 목록에 지난 날짜가 없고 PATCH availableDates에는 내일 이후 날짜만 있다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      '/seekers/7/edit',
      formApi({
        detail: ok(200, { ...DETAIL, availableDates: ['2026-12-10', '2026-12-12', '2026-12-15'] }),
      }),
    );
    await loaded();
    await waitFor(() => expect(screen.getByLabelText('제목')).toHaveValue(DETAIL.title));

    expect(screen.getByRole('list', { name: '고른 날짜 1일' })).toBeVisible();
    await user.click(dateButton('2026-12-20'));
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText('구직 글을 고쳤어요')).toBeVisible();
    expect(sentOf(fetchMock, 'PATCH')[0]?.body).toEqual({
      availableDates: ['2026-12-15', '2026-12-20'],
    });
  });

  it('[SEK-01] Given 희망 일당 글, When 시급으로 바꾸고 저장, Then PATCH에 방식과 금액이 함께 있다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers/7/edit');
    await loaded();
    expect(screen.getByLabelText('희망 일당(원)')).toHaveValue('120,000');

    await user.click(screen.getByRole('radio', { name: '시급' }));
    await user.type(screen.getByLabelText('희망 시급(원)'), '12000');
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText('구직 글을 고쳤어요')).toBeVisible();
    expect(sentOf(fetchMock, 'PATCH')[0]?.body).toEqual({
      desiredWageType: 'HOURLY',
      desiredWage: 12000,
    });
  });

  it('[SEK-01] Given 지난 날짜뿐인 글, When 날짜를 새로 골라 저장, Then PATCH availableDates는 새 날짜뿐이다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      '/seekers/7/edit',
      formApi({ detail: ok(200, { ...DETAIL, availableDates: ['2026-12-10'] }) }),
    );
    await loaded();
    await waitFor(() => expect(screen.getByLabelText('제목')).toHaveValue(DETAIL.title));

    expect(screen.getByRole('list', { name: '고른 날짜 0일' })).toBeVisible();
    await user.click(dateButton('2026-12-20'));
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText('구직 글을 고쳤어요')).toBeVisible();
    expect(sentOf(fetchMock, 'PATCH')[0]?.body).toEqual({ availableDates: ['2026-12-20'] });
  });

  it('[SEK-01] Given 목록에 없는(비활성) 지역·작업 종류 코드의 글, When 수정 화면 렌더, Then 선택 값이 그 이름으로 보인다', async () => {
    enter(
      '/seekers/7/edit',
      formApi({
        detail: ok(200, {
          ...DETAIL,
          regionCode: '11',
          regionName: '서울',
          workTypeCode: 'PRUNE',
          workTypeName: '전정',
        }),
      }),
    );
    await loaded();

    await waitFor(() =>
      expect(screen.getByRole('combobox', { name: '지역' })).toHaveTextContent('서울'),
    );
    expect(screen.getByRole('combobox', { name: /^작업 종류/ })).toHaveTextContent('전정');
  });

  it('[SEK-01] Given 바꾼 내용이 없는 수정 화면, When 렌더하고 제목을 바꿈, Then [저장] 옆에 "바꾼 내용이 없어요."가 보였다가 사라진다', async () => {
    const user = userEvent.setup();
    enter('/seekers/7/edit');
    await loaded();
    await waitFor(() => expect(screen.getByLabelText('제목')).toHaveValue(DETAIL.title));

    expect(screen.getByRole('button', { name: '저장' })).toHaveAccessibleDescription(
      '바꾼 내용이 없어요.',
    );
    expect(screen.getByText('바꾼 내용이 없어요.')).toBeVisible();

    await user.type(screen.getByLabelText('제목'), '!');

    expect(screen.queryByText('바꾼 내용이 없어요.')).toBeNull();
  });

  it('(ID 없음) Given 값을 바꾼 수정 화면, When [취소], Then "수정을 그만할까요?"가 뜨고 [계속 쓰기]는 머무른다', async () => {
    const user = userEvent.setup();
    enter('/seekers/7/edit');
    await loaded();
    await waitFor(() => expect(screen.getByLabelText('제목')).toHaveValue(DETAIL.title));

    await user.type(screen.getByLabelText('제목'), '!');
    await user.click(screen.getByRole('button', { name: '취소' }));
    expect(screen.getByRole('alertdialog', { name: '수정을 그만할까요?' })).toBeVisible();
    await user.click(screen.getByRole('button', { name: '계속 쓰기' }));

    expect(currentLocation()).toBe('/seekers/7/edit');
  });

  it('(ID 없음) Given 값을 바꾸지 않은 수정 화면, When [취소], Then 묻지 않고 /my/seeker-posts로 간다', async () => {
    const user = userEvent.setup();
    enter('/seekers/7/edit');
    await loaded();
    await waitFor(() => expect(screen.getByLabelText('제목')).toHaveValue(DETAIL.title));

    await user.click(screen.getByRole('button', { name: '취소' }));

    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    expect(currentLocation()).toBe('/my/seeker-posts');
  });

  it('[SEK-01] Given 수정 화면(workTypeCode 있음), When 작업 종류를 "작업 무관"으로 바꾸고 제목만 그대로 저장, Then PATCH 본문이 { "workTypeCode": null }이다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/seekers/7/edit');
    await loaded();
    await waitFor(() => expect(screen.getByLabelText('제목')).toHaveValue(DETAIL.title));

    await choose(user, /^작업 종류/, '작업 무관');
    await user.click(screen.getByRole('button', { name: '저장' }));

    expect(await screen.findByText('구직 글을 고쳤어요')).toBeVisible();
    expect(sentOf(fetchMock, 'PATCH')[0]?.body).toEqual({ workTypeCode: null });
    expect(currentLocation()).toBe('/my/seeker-posts');
  });

  it('[SEK-01] Given 모든 요청이 네트워크 오류, When 제목을 고쳐 저장, Then 상세 다시 받기가 실패해도 폼과 고친 제목이 그대로다', async () => {
    const user = userEvent.setup();
    let offline = false;
    const online = formApi();
    enter('/seekers/7/edit', (request) =>
      offline && request.url !== '/api/members/me'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : online(request),
    );
    await loaded();
    await waitFor(() => expect(screen.getByLabelText('제목')).toHaveValue(DETAIL.title));

    await user.type(screen.getByLabelText('제목'), ' 수정');
    offline = true;
    await user.click(screen.getByRole('button', { name: '저장' }));

    await waitFor(
      () => expect(screen.getByRole('button', { name: '저장' })).not.toHaveAttribute('aria-busy'),
      { timeout: 4000 },
    );
    expect(screen.getByLabelText('제목')).toHaveValue(`${DETAIL.title} 수정`);
  });

  it.each<[string, components['schemas']['SeekerPostDetail']]>([
    ['남의 글', { ...DETAIL, mine: false }],
    ['CLOSED 글', { ...DETAIL, status: 'CLOSED' }],
  ])('[SEK-01] Given %s의 수정 경로, When 진입, Then 권한 없음 화면이다', async (_name, detail) => {
    enter('/seekers/7/edit', formApi({ detail: ok(200, detail) }));

    expect(await screen.findByRole('heading', { name: '접근 권한이 없어요.' })).toBeVisible();
    expect(screen.queryByRole('button', { name: '저장' })).not.toBeInTheDocument();
  });
});
