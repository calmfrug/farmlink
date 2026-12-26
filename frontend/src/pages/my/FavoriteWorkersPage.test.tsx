import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { stubScreen } from '../../testing/media';
import {
  hasQuery,
  json,
  queryAnyDialog,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import { jobDetailOf, offerOf } from '../../testing/fixtures';

const ACTIVE = {
  worker: {
    id: 21,
    name: '이일꾼',
    gradeCode: 'GOOD',
    avgRating: 4.8,
    completedCount: 12,
    noShowCount90d: 1,
  },
  workerStatus: 'ACTIVE',
  offerable: true,
  togetherCount: 3,
  lastWorkedOn: '2099-11-30',
  favoritedAt: '2099-12-01T09:00:00+09:00',
} satisfies components['schemas']['FavoriteWorkerItem'];

const SUSPENDED = {
  worker: {
    id: 22,
    name: '박정지',
    gradeCode: 'NORMAL',
    avgRating: 4.1,
    completedCount: 5,
    noShowCount90d: 2,
  },
  workerStatus: 'SUSPENDED',
  offerable: false,
  togetherCount: 1,
  lastWorkedOn: '2099-10-01',
  favoritedAt: '2099-11-01T09:00:00+09:00',
} satisfies components['schemas']['FavoriteWorkerItem'];

const WITHDRAWN = {
  worker: {
    id: 23,
    name: '탈퇴회원',
    gradeCode: 'SPROUT',
    avgRating: null,
    completedCount: 0,
    noShowCount90d: 0,
  },
  workerStatus: 'WITHDRAWN',
  offerable: false,
  togetherCount: 2,
  lastWorkedOn: '2099-09-15',
  favoritedAt: '2099-10-01T09:00:00+09:00',
} satisfies components['schemas']['FavoriteWorkerItem'];

const JOB = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  regionCode: '47',
  regionName: '경북',
  cropCode: 'FRUIT',
  cropName: '과수',
  workTypeCode: 'HARVEST',
  workTypeName: '수확',
  firstWorkDate: '2099-12-10',
  lastWorkDate: '2099-12-12',
  workDayCount: 3,
  dailyWage: 100000,
  startTime: '08:00',
  restMinutes: 0,
  headcount: 3,
  remainingHeadcount: 2,
  status: 'OPEN',
  posterId: 1,
  posterName: '김농부',
  posterGradeCode: 'GOOD',
  posterAvgRating: 4.6,
  thumbnailFileId: null,
  createdAt: '2099-12-01T09:40:00+09:00',
  editable: true,
  deletable: false,
} satisfies components['schemas']['JobSummary'];

type Sent = { method: string; url: string; body: unknown };

function page<T>(content: readonly T[]) {
  return {
    content: [...content],
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
  };
}

function jobDetail(dates: readonly { date: string; remaining: number }[]): Response {
  return json(200, {
    ...jobDetailOf(),
    headcount: 3,
    workDates: dates.map(({ date }) => date),
    dateSlots: dates.map(({ date, remaining }) => ({
      workDate: date,
      acceptedCount: 3 - remaining,
      remaining,
    })),
  });
}

function favoritesApi({
  items = [ACTIVE],
  listAfterOffer,
  remove = () => new Response(null, { status: 204 }),
  offer = () => json(201, offerOf()),
  jobs = [JOB],
  detail = () =>
    jobDetail([
      { date: '2099-12-10', remaining: 1 },
      { date: '2099-12-11', remaining: 0 },
      { date: '2099-12-12', remaining: 2 },
    ]),
  sent = [],
}: {
  items?: readonly components['schemas']['FavoriteWorkerItem'][];
  listAfterOffer?: readonly components['schemas']['FavoriteWorkerItem'][];
  remove?: () => Response;
  offer?: () => Response;
  jobs?: readonly components['schemas']['JobSummary'][];
  detail?: () => Response;
  sent?: Sent[];
} = {}): ApiHandler {
  let offerCalled = false;
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && hasQuery(url, '/api/favorite-workers')) {
      const content = offerCalled && listAfterOffer !== undefined ? listAfterOffer : items;
      return Promise.resolve(json(200, page(content)));
    }
    if (method === 'GET' && hasQuery(url, '/api/jobs/mine')) {
      return Promise.resolve(json(200, page(jobs)));
    }
    if (method === 'GET' && url === '/api/jobs/101') {
      return Promise.resolve(detail());
    }
    if (method === 'DELETE' && url === '/api/favorite-workers/21') {
      sent.push(request);
      return Promise.resolve(remove());
    }
    if (method === 'POST' && url === '/api/favorite-workers/21/offers') {
      sent.push(request);
      offerCalled = true;
      return Promise.resolve(offer());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler) {
  return renderAt({ path: '/my/favorites', session: 'USER', routes: <AppRoutes />, handle });
}

function listGets(fetchMock: ReturnType<typeof enter>['fetchMock']): number {
  return requestsOf(fetchMock).filter((request) => request.startsWith('GET /api/favorite-workers?'))
    .length;
}

async function row(name: string): Promise<HTMLElement> {
  const cell = await screen.findByText(name);
  const tableRow = cell.closest('tr');
  if (tableRow === null) {
    throw new Error(`${name} 행이 없습니다.`);
  }
  return tableRow;
}

async function item(name: string): Promise<HTMLElement> {
  const cell = await screen.findByText(name);
  const listItem = cell.closest('li');
  if (listItem === null) {
    throw new Error(`${name} 항목이 없습니다.`);
  }
  return listItem;
}

async function openOffer(user: ReturnType<typeof userEvent.setup>, name = '이일꾼') {
  await user.click(within(await row(name)).getByRole('button', { name: '일 제안 보내기' }));
  const dialog = within(await screen.findByRole('dialog'));
  expect(dialog.getByText(`${name}님께 일 제안`)).toBeVisible();
  return dialog;
}

describe('다시 부르기 /my/favorites', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-06] Given 담은 작업자 셋(ACTIVE, SUSPENDED, WITHDRAWN), When `/my/favorites` 렌더, Then 이름·등급·평점·완료·노쇼·함께 일한 횟수·마지막으로 일한 날이 보이고 상태 열에 "정지"·"탈퇴"가 보이며 탈퇴 작업자의 이름은 링크가 아니다 (Vitest, MSW)', async () => {
    stubScreen(false);
    enter(favoritesApi({ items: [ACTIVE, SUSPENDED, WITHDRAWN] }));

    const active = within(await row('이일꾼'));
    expect(active.getByRole('link', { name: '이일꾼' })).toHaveAttribute('href', '/members/21');
    expect(active.getByText('우수')).toBeVisible();
    expect(active.getByText('4.8')).toBeVisible();
    expect(active.getByText('12')).toBeVisible();
    expect(active.getByText('1')).toBeVisible();
    expect(active.getByText('3회')).toBeVisible();
    expect(active.getByText('2099-11-30')).toBeVisible();

    const suspended = within(await row('박정지'));
    expect(suspended.getByRole('link', { name: '박정지' })).toHaveAttribute('href', '/members/22');
    expect(suspended.getByText('정지')).toBeVisible();

    const withdrawn = within(await row('탈퇴회원'));
    expect(withdrawn.getByText('탈퇴회원')).toBeVisible();
    expect(withdrawn.queryByRole('link', { name: '탈퇴회원' })).not.toBeInTheDocument();
    expect(withdrawn.getByText('탈퇴')).toBeVisible();
  });

  it('[SEK-06] Given 정지·탈퇴 작업자 행, When 렌더, Then [일 제안 보내기]가 비활성이고 "지금은 제안할 수 없어요."가 보인다 (Vitest, MSW)', async () => {
    stubScreen(false);
    enter(favoritesApi({ items: [ACTIVE, SUSPENDED, WITHDRAWN] }));

    const active = within(await row('이일꾼'));
    expect(active.getByRole('button', { name: '일 제안 보내기' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );

    for (const name of ['박정지', '탈퇴회원']) {
      const cells = within(await row(name));
      expect(cells.getByRole('button', { name: '일 제안 보내기' })).toHaveAttribute(
        'aria-disabled',
        'true',
      );
      expect(cells.getByText('지금은 제안할 수 없어요.')).toBeVisible();
      expect(cells.getByRole('button', { name: '빼기' })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      );
    }
  });

  it('[SEK-06] Given 담은 작업자가 없음, When 렌더, Then "담은 작업자가 없어요. 함께 일을 마친 작업자의 프로필에서 담을 수 있어요."가 보인다 (Vitest, MSW)', async () => {
    stubScreen(false);
    enter(favoritesApi({ items: [] }));

    expect(
      await screen.findByText(
        '담은 작업자가 없어요. 함께 일을 마친 작업자의 프로필에서 담을 수 있어요.',
      ),
    ).toBeVisible();
  });

  it('[SEK-06] Given 담은 작업자 행, When [빼기]를 누르고 확인, Then 확인 모달 문구가 보이고 `DELETE`를 보내며 토스트 "다시 부르기에서 뺐어요" 뒤 목록을 다시 읽는다. 취소하면 요청이 없다 (Vitest, MSW)', async () => {
    stubScreen(false);
    const sent: Sent[] = [];
    const user = userEvent.setup();
    const { fetchMock } = enter(favoritesApi({ sent }));
    await row('이일꾼');

    await user.click(within(await row('이일꾼')).getByRole('button', { name: '빼기' }));
    const cancelDialog = within(
      await screen.findByRole('alertdialog', { name: '다시 부르기에서 뺄까요?' }),
    );
    expect(
      cancelDialog.getByText('빼도 작업자에게 알림이 가지 않아요. 나중에 다시 담을 수 있어요.'),
    ).toBeVisible();
    await user.click(cancelDialog.getByRole('button', { name: '닫기' }));
    expect(sent).toEqual([]);

    await user.click(within(await row('이일꾼')).getByRole('button', { name: '빼기' }));
    const dialog = within(
      await screen.findByRole('alertdialog', { name: '다시 부르기에서 뺄까요?' }),
    );
    await user.click(dialog.getByRole('button', { name: '빼기' }));

    expect(await screen.findByText('다시 부르기에서 뺐어요')).toBeVisible();
    expect(sent.map(({ method, url }) => `${method} ${url}`)).toEqual([
      'DELETE /api/favorite-workers/21',
    ]);
    await waitFor(() => expect(listGets(fetchMock)).toBe(2));
  });

  it('[SEK-06] Given 빼기가 404 NOT_FOUND를 돌려줌, When [빼기] 확인, Then 3절 문구 토스트 후 목록을 다시 읽는다 (Vitest, MSW)', async () => {
    stubScreen(false);
    const user = userEvent.setup();
    const { fetchMock } = enter(
      favoritesApi({
        remove: () =>
          json(404, { code: 'NOT_FOUND', message: '담지 않은 작업자예요.', fieldErrors: [] }),
      }),
    );
    await row('이일꾼');

    await user.click(within(await row('이일꾼')).getByRole('button', { name: '빼기' }));
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '빼기' }),
    );

    expect(await screen.findByText('요청한 내용을 찾을 수 없어요')).toBeVisible();
    await waitFor(() => expect(listGets(fetchMock)).toBe(2));
  });

  it('[SEK-07] Given ACTIVE 작업자 행과 내 모집중 공고, When [일 제안 보내기]에서 공고와 날짜를 고르고 [제안 보내기], Then `POST /api/favorite-workers/{workerId}/offers`에 `jobPostId`와 `workDates`가 가고 모달이 닫히며 토스트 "일을 제안했어요. 작업자가 응답하면 알림이 와요."가 보인다 (Vitest, MSW)', async () => {
    stubScreen(false);
    const sent: Sent[] = [];
    const user = userEvent.setup();
    enter(favoritesApi({ sent }));

    const dialog = await openOffer(user);
    await user.click(await dialog.findByRole('radio', { name: /^사과 수확/ }));
    await dialog.findByRole('checkbox', { name: /^12\/10/ });
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    expect(
      await screen.findByText('일을 제안했어요. 작업자가 응답하면 알림이 와요.'),
    ).toBeVisible();
    expect(queryAnyDialog()).not.toBeInTheDocument();
    expect(sent.map(({ method, url, body }) => ({ method, url, body }))).toEqual([
      {
        method: 'POST',
        url: '/api/favorite-workers/21/offers',
        body: { jobPostId: 101, workDates: ['2099-12-10', '2099-12-12'] },
      },
    ]);
  });

  it('[SEK-07] Given 작업자 대상 모달, When 공고를 고름, Then 날짜는 마감하지 않은 모든 날짜가 처음에 골라져 있고 "겹치는 날" 줄이 없다. 날짜를 하나도 고르지 않으면 [제안 보내기]가 비활성이다 (Vitest, MSW)', async () => {
    stubScreen(false);
    const user = userEvent.setup();
    enter(favoritesApi());

    const dialog = await openOffer(user);
    await user.click(await dialog.findByRole('radio', { name: /^사과 수확/ }));

    expect(await dialog.findByRole('checkbox', { name: /^12\/10/ })).toBeChecked();
    expect(dialog.getByRole('checkbox', { name: /^12\/11.*마감/ })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(dialog.getByRole('checkbox', { name: /^12\/12/ })).toBeChecked();
    expect(dialog.queryByText(/겹치는 날/)).not.toBeInTheDocument();
    expect(dialog.queryByText('일할 수 있는 날')).not.toBeInTheDocument();

    await user.click(dialog.getByRole('checkbox', { name: /^12\/10/ }));
    await user.click(dialog.getByRole('checkbox', { name: /^12\/12/ }));
    expect(dialog.getByRole('button', { name: '제안 보내기' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it('[SEK-07] Given 제안이 409 DUPLICATE를 돌려줌, When [제안 보내기], Then 모달 안에 서버 message가 남고, 404 NOT_FOUND면 모달이 닫히고 목록을 다시 읽는다 (Vitest, MSW)', async () => {
    stubScreen(false);
    const user = userEvent.setup();
    let attempts = 0;
    const { fetchMock } = enter(
      favoritesApi({
        offer: () => {
          attempts += 1;
          return attempts === 1
            ? json(409, {
                code: 'DUPLICATE',
                message: '이미 제안한 공고예요.',
                fieldErrors: [],
              })
            : json(404, { code: 'NOT_FOUND', message: '작업자를 찾지 못했어요.', fieldErrors: [] });
        },
      }),
    );

    const dialog = await openOffer(user);
    await user.click(await dialog.findByRole('radio', { name: /^사과 수확/ }));
    await dialog.findByRole('checkbox', { name: /^12\/10/ });
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    expect(await dialog.findByText('이미 제안한 공고예요.')).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
    await waitFor(() => expect(listGets(fetchMock)).toBeGreaterThanOrEqual(2));
    const before404 = listGets(fetchMock);

    await waitFor(() =>
      expect(dialog.getByRole('button', { name: '제안 보내기' })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    await waitFor(() => expect(queryAnyDialog()).not.toBeInTheDocument());
    expect(await screen.findByText('요청한 내용을 찾을 수 없어요')).toBeVisible();
    await waitFor(() => expect(listGets(fetchMock)).toBeGreaterThan(before404));
  });

  it('[SEK-07] Given 제안이 409로 실패하고 목록이 비어 버림, When [제안 보내기], Then 모달과 서버 message와 입력값이 남는다 (Vitest, MSW)', async () => {
    stubScreen(false);
    const user = userEvent.setup();
    enter(
      favoritesApi({
        listAfterOffer: [],
        offer: () =>
          json(409, {
            code: 'DUPLICATE',
            message: '이미 제안한 공고예요.',
            fieldErrors: [],
          }),
      }),
    );

    const dialog = await openOffer(user);
    await user.click(await dialog.findByRole('radio', { name: /^사과 수확/ }));
    await dialog.findByRole('checkbox', { name: /^12\/10/ });
    await user.type(dialog.getByLabelText('남길 말'), '함께 일해요');
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    expect(await dialog.findByText('이미 제안한 공고예요.')).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
    expect(within(screen.getByRole('dialog')).getByLabelText('남길 말')).toHaveValue('함께 일해요');
    expect(
      await screen.findByText(
        '담은 작업자가 없어요. 함께 일을 마친 작업자의 프로필에서 담을 수 있어요.',
      ),
    ).toBeVisible();
  });
});

describe('다시 부르기 /my/favorites 좁은 화면', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-06] Given 좁은 화면, When `/my/favorites`를 그림, Then 표가 없고 "다시 부르기" 목록에 값과 버튼이 보인다 (Vitest, MSW)', async () => {
    stubScreen(true);
    enter(favoritesApi({ items: [ACTIVE, SUSPENDED, WITHDRAWN] }));
    await screen.findByRole('list', { name: '다시 부르기' });

    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    const active = within(await item('이일꾼'));
    expect(active.getByRole('link', { name: '이일꾼' })).toHaveAttribute('href', '/members/21');
    expect(active.getByText('우수')).toBeVisible();
    expect(active.getByText('평점 4.8')).toBeVisible();
    expect(active.getByText('완료 12')).toBeVisible();
    expect(active.getByText('노쇼 1')).toBeVisible();
    expect(active.getByText('함께 일한 횟수 3회')).toBeVisible();
    expect(active.getByText('마지막으로 일한 날 2099-11-30')).toBeVisible();
    expect(active.getByRole('button', { name: '일 제안 보내기' })).toBeVisible();
    expect(active.getByRole('button', { name: '빼기' })).toBeVisible();

    const suspended = within(await item('박정지'));
    expect(suspended.getByText('정지')).toBeVisible();
    expect(suspended.getByRole('button', { name: '일 제안 보내기' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(suspended.getByText('지금은 제안할 수 없어요.')).toBeVisible();

    const withdrawn = within(await item('탈퇴회원'));
    expect(withdrawn.getByText('탈퇴')).toBeVisible();
    expect(withdrawn.queryByRole('link', { name: '탈퇴회원' })).not.toBeInTheDocument();
    expect(withdrawn.getByRole('button', { name: '빼기' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });
});

describe('다시 부르기 /my/favorites 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-06] Given 받은 회원 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(favoritesApi());
    await row('이일꾼');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(await row('이일꾼')).toBeVisible();
  });
});
