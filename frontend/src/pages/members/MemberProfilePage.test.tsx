import { cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { REPORT_CONTENT, withReportApi, type SentReport } from '../../testing/reports';
import {
  hasQuery,
  flushQueryNotifications,
  json,
  renderAt,
  requestsOf,
  urlOf,
  type ApiHandler,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';

const PROFILE = {
  id: 7,
  name: '김농부',
  gradeCode: 'GOOD',
  gradeName: '우수',
  avgRating: 4.6,
  reviewCount: 12,
  completedCount: 31,
  noShowCount90d: 2,
} satisfies components['schemas']['MemberProfile'];

const REVIEWS = [
  {
    id: 1,
    reviewerName: '이일꾼',
    rating: 5,
    comment: '시간을 잘 지킵니다.',
    createdAt: '2099-12-15T09:30:00+09:00',
  },
  {
    id: 2,
    reviewerName: '박과수',
    rating: 3,
    createdAt: '2099-12-16T10:00:00+09:00',
  },
] satisfies components['schemas']['ReviewItem'][];

type Sent = { method: string; url: string; body: unknown };

const FAVORITE_ITEM = {
  worker: {
    id: 7,
    name: '김농부',
    gradeCode: 'GOOD',
    avgRating: 4.6,
    completedCount: 31,
    noShowCount90d: 2,
  },
  workerStatus: 'ACTIVE',
  offerable: true,
  togetherCount: 1,
  lastWorkedOn: '2099-11-30',
  favoritedAt: '2099-12-01T09:00:00+09:00',
} satisfies components['schemas']['FavoriteWorkerItem'];

function page<T>(content: readonly T[]) {
  return {
    content: [...content],
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
  };
}

function memberApi({
  profile = () => json(200, PROFILE),
  reviews = REVIEWS,
  sent = [],
  state = () => json(200, { eligible: true, favorited: false }),
  add = () => json(201, FAVORITE_ITEM),
  remove = () => new Response(null, { status: 204 }),
  stateRequests = [],
  favoriteRequests = [],
}: {
  profile?: () => Response;
  reviews?: readonly components['schemas']['ReviewItem'][];
  sent?: Sent[];
  state?: () => Response;
  add?: () => Response;
  remove?: () => Response;
  stateRequests?: Sent[];
  favoriteRequests?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url === '/api/members/7/profile') {
      return Promise.resolve(profile());
    }
    if (method === 'GET' && hasQuery(url, '/api/members/7/reviews')) {
      sent.push(request);
      return Promise.resolve(json(200, page(reviews)));
    }
    if (method === 'GET' && url === '/api/favorite-workers/7/state') {
      stateRequests.push(request);
      return Promise.resolve(state());
    }
    if (method === 'POST' && url === '/api/favorite-workers') {
      favoriteRequests.push(request);
      return Promise.resolve(add());
    }
    if (method === 'DELETE' && url === '/api/favorite-workers/7') {
      favoriteRequests.push(request);
      return Promise.resolve(remove());
    }
    return undefined;
  };
}

function reviewItem(name: string): HTMLElement {
  const item = screen.getByText(new RegExp(`^${name}, `)).closest('li');
  if (item === null) {
    throw new Error(`${name} 평가 항목이 없습니다.`);
  }
  return item;
}

function enter(handle: ApiHandler, path = '/members/7') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

describe('회원 프로필 /members/:id', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[REV-01] Given MemberProfile, When 렌더, Then name, gradeCode 배지, avgRating, reviewCount, completedCount, noShowCount90d가 보인다', async () => {
    enter(memberApi());

    expect(await screen.findByRole('heading', { name: '김농부' })).toBeVisible();
    const summary = within(screen.getByRole('region', { name: '회원 요약' }));
    expect(screen.getByText('우수')).toBeVisible();
    expect(summary.getByText('4.6')).toBeVisible();
    expect(summary.getByText('평가 12개')).toBeVisible();
    expect(summary.getByText('31번')).toBeVisible();
    expect(summary.getByText('2번')).toBeVisible();
  });

  it('[REV-01] Given avgRating이 없는 회원, When 렌더, Then 평균 평점이 "-"다', async () => {
    enter(memberApi({ profile: () => json(200, { ...PROFILE, avgRating: null, reviewCount: 0 }) }));

    await screen.findByRole('heading', { name: '김농부' });
    const summary = within(screen.getByRole('region', { name: '회원 요약' }));
    expect(summary.getByText('-')).toBeVisible();
  });

  it('[REV-01] Given 받은 평가 2건, When 렌더, Then 행마다 reviewerName, rating, comment, createdAt이 보인다', async () => {
    enter(memberApi());

    await screen.findByText(/^이일꾼, /);
    const first = within(reviewItem('이일꾼'));
    expect(first.getByText('5점')).toBeVisible();
    expect(first.getByText('시간을 잘 지킵니다.')).toBeVisible();
    expect(first.getByText('이일꾼, 2099년 12월 15일')).toBeVisible();
    const second = within(reviewItem('박과수'));
    expect(second.getByText('3점')).toBeVisible();
    expect(second.getByText('박과수, 2099년 12월 16일')).toBeVisible();
  });

  it('[REV-01] Given 두 줄로 쓴 평가, When 렌더, Then 줄마다 나뉘어 보인다', async () => {
    enter(
      memberApi({ reviews: [{ ...REVIEWS[0], comment: '시간을 잘 지켜요.\n다음에도 부를게요.' }] }),
    );

    expect(await screen.findByText('시간을 잘 지켜요.')).toBeVisible();
    expect(screen.getByText('다음에도 부를게요.')).toBeVisible();
  });

  it('[REV-01] Given 받은 평가 0건, When 렌더, Then "받은 평가가 없어요."다', async () => {
    enter(memberApi({ reviews: [] }));

    expect(await screen.findByText('받은 평가가 없어요.')).toBeVisible();
  });

  it('[REV-01] Given URL page=2, When 렌더, Then GET /api/members/{id}/reviews에 page=1이다', async () => {
    const sent: Sent[] = [];
    enter(memberApi({ sent }), '/members/7?page=2');
    await screen.findByText(/^이일꾼, /);

    expect(new URLSearchParams(sent[0]?.url.split('?')[1]).get('page')).toBe('1');
  });

  it('[REV-01] Given 프로필 404, When 렌더, Then "회원을 찾을 수 없어요."와 /jobs 링크다', async () => {
    enter(
      memberApi({
        profile: () => json(404, { code: 'NOT_FOUND', message: '', fieldErrors: [] }),
      }),
    );

    expect(await screen.findByText('회원을 찾을 수 없어요.')).toBeVisible();
    expect(screen.getByRole('link', { name: '목록으로' })).toHaveAttribute('href', '/jobs');
  });

  it('[REV-01] Given 숫자가 아닌 id, When 렌더, Then 요청 없이 "회원을 찾을 수 없어요."다', async () => {
    const { fetchMock } = enter(memberApi(), '/members/abc');

    expect(await screen.findByText('회원을 찾을 수 없어요.')).toBeVisible();
    expect(fetchMock.mock.calls.some(([input]) => urlOf(input).includes('/profile'))).toBe(false);
  });

  it('[REV-01] Given id가 내 id가 아님, When 렌더, Then [신고하기]가 보인다. 내 id면 없다', async () => {
    enter(memberApi());
    expect(await screen.findByRole('button', { name: '신고하기' })).toBeVisible();
  });

  it('[REV-01][RPT-02] Given id가 내 id, When 렌더, Then [신고하기]가 없다', async () => {
    enter(
      (request) =>
        request.url === '/api/members/1/profile'
          ? Promise.resolve(json(200, { ...PROFILE, id: 1, name: '김농부' }))
          : hasQuery(request.url, '/api/members/1/reviews')
            ? Promise.resolve(json(200, page([])))
            : undefined,
      '/members/1',
    );

    await screen.findByRole('heading', { name: '김농부' });
    expect(screen.queryByRole('button', { name: '신고하기' })).not.toBeInTheDocument();
  });
});

describe('회원 프로필 /members/:id 신고', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-01] Given 회원 프로필, When 제출, Then 본문에 targetId=프로필 id만 있다', async () => {
    const user = userEvent.setup();
    const sent: SentReport[] = [];
    enter(withReportApi(memberApi(), sent));
    await user.click(await screen.findByRole('button', { name: '신고하기' }));
    const dialog = within(await screen.findByRole('dialog'));
    await user.click(await dialog.findByRole('combobox', { name: '사유 유형' }));
    await user.click(await screen.findByRole('option', { name: '노쇼' }));
    await user.type(dialog.getByLabelText('신고 내용'), REPORT_CONTENT);
    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({
      targetId: 7,
      reasonType: 'NO_SHOW',
      content: REPORT_CONTENT,
    });
  });
});

describe('회원 프로필 /members/:id 다시 부르기', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-06] Given 함께 일한 작업자의 프로필(`eligible` true, `favorited` false), When 렌더, Then [다시 부르기에 담기]가 있고 누르면 `POST /api/favorite-workers`를 보내고 토스트 "다시 부르기에 담았어요"가 보인다 (Vitest, MSW)', async () => {
    const stateRequests: Sent[] = [];
    const favoriteRequests: Sent[] = [];
    enter(
      memberApi({
        state: () => json(200, { eligible: true, favorited: favoriteRequests.length > 0 }),
        stateRequests,
        favoriteRequests,
      }),
    );
    const user = userEvent.setup();

    await user.click(await screen.findByRole('button', { name: '다시 부르기에 담기' }));

    expect(await screen.findByText('다시 부르기에 담았어요')).toBeVisible();
    expect(await screen.findByRole('button', { name: '담은 작업자 빼기' })).toBeVisible();
    expect(favoriteRequests.map(({ method, url, body }) => ({ method, url, body }))).toEqual([
      { method: 'POST', url: '/api/favorite-workers', body: { workerId: 7 } },
    ]);
    await waitFor(() => expect(stateRequests).toHaveLength(2));
  });

  it('[SEK-06] Given `favorited`가 true인 프로필, When 렌더, Then [담은 작업자 빼기]가 있고 누르면 `DELETE`를 보내고 토스트 "다시 부르기에서 뺐어요"가 보인다 (Vitest, MSW)', async () => {
    const stateRequests: Sent[] = [];
    const favoriteRequests: Sent[] = [];
    enter(
      memberApi({
        state: () => json(200, { eligible: false, favorited: true }),
        stateRequests,
        favoriteRequests,
      }),
    );
    const user = userEvent.setup();

    await user.click(await screen.findByRole('button', { name: '담은 작업자 빼기' }));

    expect(await screen.findByText('다시 부르기에서 뺐어요')).toBeVisible();
    expect(favoriteRequests.map(({ method, url }) => `${method} ${url}`)).toEqual([
      'DELETE /api/favorite-workers/7',
    ]);
    await waitFor(() => expect(stateRequests).toHaveLength(2));
  });

  it('[SEK-06] Given `eligible`과 `favorited`가 모두 false인 프로필, When 렌더, Then 담기 버튼이 없다. 내 프로필에서도 없고 상태 요청을 보내지 않는다 (Vitest, MSW)', async () => {
    const stateRequests: Sent[] = [];
    enter(
      memberApi({
        state: () => json(200, { eligible: false, favorited: false }),
        stateRequests,
      }),
    );

    await screen.findByRole('heading', { name: '김농부' });
    await waitFor(() => expect(stateRequests).toHaveLength(1));
    await flushQueryNotifications();
    expect(screen.queryByRole('button', { name: '다시 부르기에 담기' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '담은 작업자 빼기' })).not.toBeInTheDocument();

    cleanup();
    const fetchMock = enter(
      (request) =>
        request.url === '/api/members/1/profile'
          ? Promise.resolve(json(200, { ...PROFILE, id: 1, name: '김농부' }))
          : hasQuery(request.url, '/api/members/1/reviews')
            ? Promise.resolve(json(200, page([])))
            : undefined,
      '/members/1',
    ).fetchMock;
    await screen.findByRole('heading', { name: '김농부' });
    expect(screen.queryByRole('button', { name: '다시 부르기에 담기' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '담은 작업자 빼기' })).not.toBeInTheDocument();
    expect(requestsOf(fetchMock).some((request) => request.includes('/api/favorite-workers'))).toBe(
      false,
    );
  });

  it('[SEK-06] Given 담기가 409 BLOCKED를 돌려줌, When [다시 부르기에 담기], Then 서버 message 토스트가 보이고 상태를 다시 읽는다 (Vitest, MSW)', async () => {
    const stateRequests: Sent[] = [];
    const message = '차단 관계인 회원은 담을 수 없어요.';
    enter(
      memberApi({
        add: () => json(409, { code: 'BLOCKED', message, fieldErrors: [] }),
        stateRequests,
      }),
    );
    const user = userEvent.setup();

    await user.click(await screen.findByRole('button', { name: '다시 부르기에 담기' }));

    expect(await screen.findByText(message)).toBeVisible();
    await waitFor(() => expect(stateRequests).toHaveLength(2));
  });

  it('[SEK-06] Given 관리자가 회원 프로필 경로에 들어감, When 렌더, Then 상태 요청을 보내지 않는다 (Vitest, MSW)', async () => {
    const { fetchMock } = renderAt({
      path: '/members/7',
      session: 'ADMIN',
      routes: <AppRoutes />,
      handle: memberApi(),
    });

    expect(await screen.findByRole('heading', { name: '접근 권한이 없어요.' })).toBeVisible();
    expect(requestsOf(fetchMock).some((request) => request.includes('/api/favorite-workers'))).toBe(
      false,
    );
  });

  it('[SEK-06] Given 상태 조회가 실패함, When 렌더, Then 프로필은 그대로 보이고 담기 버튼이 없다 (Vitest, MSW)', async () => {
    const stateRequests: Sent[] = [];
    enter(
      memberApi({
        state: () => json(404, { code: 'NOT_FOUND', message: '', fieldErrors: [] }),
        stateRequests,
      }),
    );

    expect(await screen.findByRole('heading', { name: '김농부' })).toBeVisible();
    await waitFor(() => expect(stateRequests).toHaveLength(1));
    await flushQueryNotifications();
    expect(screen.queryByRole('button', { name: '다시 부르기에 담기' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '담은 작업자 빼기' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: '신고하기' })).toBeVisible();
  });
});

describe('회원 프로필 /members/:id 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[REV-01] Given 받은 회원 요약과 받은 평가, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(memberApi());
    await screen.findByText(/^이일꾼, /);

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(2));
    expect(screen.getByText(/^이일꾼, /)).toBeVisible();
  });
});
