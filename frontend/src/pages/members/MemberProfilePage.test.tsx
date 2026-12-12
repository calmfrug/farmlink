import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { REPORT_CONTENT, withReportApi, type SentReport } from '../../testing/reports';
import { json, renderAt, urlOf, type ApiHandler } from '../../testing/session';

const PROFILE = {
  id: 7,
  name: '김농부',
  gradeCode: 'GOOD',
  gradeName: '우수',
  avgRating: 4.6,
  reviewCount: 12,
  completedCount: 31,
  noShowCount90d: 2,
};

const REVIEWS = [
  {
    id: 1,
    applicationId: 30,
    reviewerId: 9,
    reviewerName: '이일꾼',
    rating: 5,
    comment: '시간을 잘 지킵니다.',
    createdAt: '2099-12-15T09:30:00+09:00',
  },
  {
    id: 2,
    applicationId: 31,
    reviewerId: 10,
    reviewerName: '박과수',
    rating: 3,
    createdAt: '2099-12-16T10:00:00+09:00',
  },
];

type Sent = { method: string; url: string; body: unknown };

function page(content: readonly unknown[]) {
  return {
    content,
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
}: {
  profile?: () => Response;
  reviews?: readonly unknown[];
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url === '/api/members/7/profile') {
      return Promise.resolve(profile());
    }
    if (method === 'GET' && url.startsWith('/api/members/7/reviews?')) {
      sent.push(request);
      return Promise.resolve(json(200, page(reviews)));
    }
    return undefined;
  };
}

function reviewItem(name: string): HTMLElement {
  const item = screen.getByText(name).closest('li');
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
    expect(summary.getByText('우수')).toBeVisible();
    expect(summary.getByText('4.6')).toBeVisible();
    expect(summary.getByText('12건')).toBeVisible();
    expect(summary.getByText('31건')).toBeVisible();
    expect(summary.getByText('2일')).toBeVisible();
  });

  it('[REV-01] Given avgRating이 없는 회원, When 렌더, Then 평균 평점이 "-"다', async () => {
    enter(memberApi({ profile: () => json(200, { ...PROFILE, avgRating: null, reviewCount: 0 }) }));

    await screen.findByRole('heading', { name: '김농부' });
    const summary = within(screen.getByRole('region', { name: '회원 요약' }));
    expect(summary.getByText('-')).toBeVisible();
  });

  it('[REV-01] Given 받은 평가 2건, When 렌더, Then 행마다 reviewerName, rating, comment, createdAt이 보인다', async () => {
    enter(memberApi());

    await screen.findByText('이일꾼');
    const first = within(reviewItem('이일꾼'));
    expect(first.getByText('★ 5')).toBeVisible();
    expect(first.getByText('시간을 잘 지킵니다.')).toBeVisible();
    expect(first.getByText('2099-12-15 09:30')).toBeVisible();
    const second = within(reviewItem('박과수'));
    expect(second.getByText('★ 3')).toBeVisible();
    expect(second.getByText('2099-12-16 10:00')).toBeVisible();
  });

  it('[REV-01] Given 받은 평가 0건, When 렌더, Then "받은 평가가 없습니다."다', async () => {
    enter(memberApi({ reviews: [] }));

    expect(await screen.findByText('받은 평가가 없습니다.')).toBeVisible();
  });

  it('[REV-01] Given URL page=2, When 렌더, Then GET /api/members/{id}/reviews에 page=1이다', async () => {
    const sent: Sent[] = [];
    enter(memberApi({ sent }), '/members/7?page=2');
    await screen.findByText('이일꾼');

    expect(new URLSearchParams(sent[0]?.url.split('?')[1]).get('page')).toBe('1');
  });

  it('[REV-01] Given 프로필 404, When 렌더, Then "회원을 찾을 수 없습니다."와 /jobs 링크다', async () => {
    enter(
      memberApi({
        profile: () => json(404, { code: 'NOT_FOUND', message: '', fieldErrors: [] }),
      }),
    );

    expect(await screen.findByText('회원을 찾을 수 없습니다.')).toBeVisible();
    expect(screen.getByRole('link', { name: '목록으로' })).toHaveAttribute('href', '/jobs');
  });

  it('[REV-01] Given 숫자가 아닌 id, When 렌더, Then 요청 없이 "회원을 찾을 수 없습니다."다', async () => {
    const { fetchMock } = enter(memberApi(), '/members/abc');

    expect(await screen.findByText('회원을 찾을 수 없습니다.')).toBeVisible();
    expect(fetchMock.mock.calls.some(([input]) => urlOf(input).includes('/profile'))).toBe(false);
  });

  it('[REV-01] Given id가 내 id가 아님, When 렌더, Then [신고하기]가 보인다. 내 id면 없다', async () => {
    enter(memberApi());
    expect(await screen.findByRole('button', { name: '신고하기' })).toBeVisible();
  });

  it('[REV-01] Given id가 내 id, When 렌더, Then [신고하기]가 없다', async () => {
    enter(
      (request) =>
        request.url === '/api/members/1/profile'
          ? Promise.resolve(json(200, { ...PROFILE, id: 1, name: '김농부' }))
          : request.url.startsWith('/api/members/1/reviews?')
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
    await user.selectOptions(await dialog.findByRole('combobox', { name: '사유 유형' }), 'NO_SHOW');
    await user.type(dialog.getByLabelText('신고 내용'), REPORT_CONTENT);
    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({
      targetId: 7,
      reasonType: 'NO_SHOW',
      content: REPORT_CONTENT,
    });
  });

  it('[RPT-02] Given 대상이 나 자신(내 프로필), When 렌더, Then [신고하기]가 없다', async () => {
    enter(
      (request) =>
        request.url === '/api/members/1/profile'
          ? Promise.resolve(json(200, { ...PROFILE, id: 1 }))
          : request.url.startsWith('/api/members/1/reviews?')
            ? Promise.resolve(json(200, page([])))
            : undefined,
      '/members/1',
    );

    await screen.findByRole('heading', { name: '김농부' });
    expect(screen.queryByRole('button', { name: '신고하기' })).not.toBeInTheDocument();
  });
});
