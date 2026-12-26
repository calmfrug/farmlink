import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { stubScreen } from '../../testing/media';
import { hasQuery, json, renderAt, type ApiHandler } from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import { jobDetailOf, offerOf } from '../../testing/fixtures';

const MY_ID = 1;

const DETAIL = {
  ...jobDetailOf(),
  id: 101,
  title: '사과 수확 일손 구합니다',
  regionCode: '47',
  regionName: '경북',
  firstWorkDate: '2099-12-10',
  lastWorkDate: '2099-12-14',
  workDayCount: 3,
  dailyWage: 120000,
  headcount: 5,
  remainingHeadcount: 2,
  status: 'OPEN',
  posterId: MY_ID,
  posterName: '김농부',
  createdAt: '2099-12-01T09:40:00+09:00',
  workDates: ['2099-12-10', '2099-12-12', '2099-12-14'],
  dateSlots: [
    { workDate: '2099-12-10', acceptedCount: 0, remaining: 5 },
    { workDate: '2099-12-12', acceptedCount: 0, remaining: 5 },
    { workDate: '2099-12-14', acceptedCount: 0, remaining: 5 },
  ],
  files: [],
  poster: { id: MY_ID, name: '김농부', gradeCode: 'GOOD', avgRating: 4.6, completedCount: 12 },
  hasActiveApplications: false,
} satisfies components['schemas']['JobDetail'];

const JOB = {
  id: 101,
  title: DETAIL.title,
  status: 'OPEN',
  regionCode: '47',
  regionName: '경북',
  firstWorkDate: DETAIL.firstWorkDate,
  lastWorkDate: DETAIL.lastWorkDate,
  startTime: '08:00',
  restMinutes: 0,
  workDates: DETAIL.workDates,
  dailyWage: DETAIL.dailyWage,
  remainingHeadcount: 2,
} satisfies components['schemas']['JobOfferJob'];

const OFFERED = {
  id: 61,
  seekerPostId: 5,
  status: 'OFFERED',
  acceptable: true,
  message: '와 주세요.',
  workDates: ['2099-12-10', '2099-12-12'],
  offeredAt: '2099-12-02T10:15:00+09:00',
  job: JOB,
  poster: null,
  worker: {
    id: 21,
    name: '이영희',
    gradeCode: 'GOOD',
    avgRating: 4.7,
    completedCount: 15,
    noShowCount90d: 2,
  },
} satisfies components['schemas']['JobOfferItem'];

type Sent = { method: string; url: string };

function offersApi({
  items = [OFFERED],
  sent = [],
}: { items?: readonly components['schemas']['JobOfferItem'][]; sent?: Sent[] } = {}): ApiHandler {
  let canceled = false;
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url === '/api/jobs/101') {
      return Promise.resolve(json(200, DETAIL));
    }
    if (method === 'GET' && hasQuery(url, '/api/jobs/101/offers')) {
      sent.push(request);
      const content = canceled
        ? [offerOf({ ...OFFERED, status: 'CANCELED', canceledBy: 'POSTER' })]
        : items;
      return Promise.resolve(
        json(200, {
          content: [...content],
          page: 0,
          size: 20,
          totalElements: content.length,
          totalPages: content.length === 0 ? 0 : 1,
        }),
      );
    }
    if (method === 'POST' && url === '/api/offers/61/cancel') {
      sent.push(request);
      canceled = true;
      return Promise.resolve(json(200, { ...OFFERED, status: 'CANCELED' }));
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/my/jobs/101/applicants?tab=offers') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

async function row(name: string): Promise<HTMLElement> {
  const link = await screen.findByRole('link', { name });
  const item = link.closest('li');
  if (item === null) {
    throw new Error(`${name} 행이 없습니다.`);
  }
  return item;
}

describe('지원자 관리 보낸 제안 탭', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-03] Given 지원자 관리 ?tab=offers, When 진입, Then [보낸 제안]이 선택되고 구직자 정보와 상태 배지가 보인다', async () => {
    const sent: Sent[] = [];
    enter(offersApi({ sent }));
    const cells = within(await row('이영희'));

    expect(screen.getByRole('button', { name: '보낸 제안' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    expect(screen.getByRole('button', { name: '지원자' })).toHaveAttribute('aria-pressed', 'false');
    expect(screen.queryByRole('group', { name: '작업일' })).not.toBeInTheDocument();
    expect(cells.getByText('우수')).toBeVisible();
    expect(cells.getByText('4.7')).toBeVisible();
    expect(cells.getByText('15번 일함')).toBeVisible();
    expect(cells.getByText('노쇼 2번')).toBeVisible();
    expect(cells.getByText('응답 대기')).toBeVisible();
    expect(sent.map((request) => request.url)).toContain('/api/jobs/101/offers?page=0');
  });

  it('[SEK-03] Given 보낸 제안 탭, When 제안 행을 그림, Then 제안한 날짜가 보인다', async () => {
    enter(offersApi());
    const cells = within(await row('이영희'));

    expect(cells.getByText('12/10, 12/12에 와 달라고 했어요')).toBeVisible();
  });

  it('[SEK-03] Given 보낸 제안 0건, When 탭 진입, Then 빈 상태 문구와 [작업자 찾기] 링크가 보인다', async () => {
    enter(offersApi({ items: [] }));

    expect(await screen.findByText('보낸 제안이 없어요.')).toBeVisible();
    expect(
      within(screen.getByRole('main')).getByRole('link', { name: '작업자 찾기' }),
    ).toHaveAttribute('href', '/seekers');
  });

  it('[SEK-03] Given OFFERED 행, When [철회] 모달 확인, Then 철회 요청 후 토스트 "제안을 철회했어요"이고 행이 CANCELED다', async () => {
    const sent: Sent[] = [];
    enter(offersApi({ sent }));
    const user = userEvent.setup();
    await user.click(within(await row('이영희')).getByRole('button', { name: '철회' }));
    const dialog = within(screen.getByRole('alertdialog', { name: '제안을 철회할까요?' }));
    expect(dialog.getByText('철회한 제안은 되돌릴 수 없어요.')).toBeVisible();
    await user.click(dialog.getByRole('button', { name: '철회' }));

    expect(await screen.findByText('제안을 철회했어요')).toBeVisible();
    await waitFor(() =>
      expect(
        within(screen.getByRole('list', { name: DETAIL.title })).getByText('취소'),
      ).toBeVisible(),
    );
    expect(
      within(screen.getByRole('list', { name: DETAIL.title })).queryByRole('button', {
        name: '철회',
      }),
    ).toBeNull();
    expect(sent.filter((request) => request.method === 'POST').map((r) => r.url)).toEqual([
      '/api/offers/61/cancel',
    ]);
  });

  it('[SEK-03] Given 지원자 탭, When [보낸 제안] 선택, Then tab=offers로 바뀐다', async () => {
    enter(offersApi(), '/my/jobs/101/applicants');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: '보낸 제안' }));

    expect(await screen.findByRole('link', { name: '이영희' })).toBeVisible();
    expect(screen.getByRole('button', { name: '보낸 제안' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    expect(screen.getByTestId('location')).toHaveTextContent('tab=offers');
  });
});

describe('지원자 관리 보낸 제안 탭 좁은 화면', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function item(name: string): Promise<HTMLElement> {
    const link = await screen.findByRole('link', { name });
    const li = link.closest('li');
    if (li === null) {
      throw new Error(`${name} 항목이 없습니다.`);
    }
    return li;
  }

  it('[SEK-03] Given 좁은 화면 보낸 제안 탭, When 그림, Then 표가 없고 공고 제목 목록 항목에 값이 보인다', async () => {
    stubScreen(true);
    enter(offersApi());
    await screen.findByRole('list', { name: DETAIL.title });

    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    const cells = within(await item('이영희'));
    expect(cells.getByRole('link', { name: '이영희' })).toHaveAttribute('href', '/members/21');
    expect(cells.getByText('우수')).toBeVisible();
    expect(cells.getByText('응답 대기')).toBeVisible();
    expect(cells.getByText('4.7')).toBeVisible();
    expect(cells.queryByText('-')).toBeNull();
    expect(cells.getByText('15번 일함')).toBeVisible();
    expect(cells.getByText('노쇼 2번')).toBeVisible();
    expect(cells.getByText('12/10, 12/12에 와 달라고 했어요')).toBeVisible();
    expect(cells.getByText('와 주세요.')).toBeVisible();
    expect(cells.getByText('12월 2일 10:15')).toBeVisible();
  });

  it('[SEK-03] Given 좁은 화면 OFFERED 제안, When [철회]를 확인, Then 철회 요청과 토스트 뒤 CANCELED 항목이 된다', async () => {
    stubScreen(true);
    const sent: Sent[] = [];
    enter(offersApi({ sent }));
    const user = userEvent.setup();
    await screen.findByRole('list', { name: DETAIL.title });

    await user.click(within(await item('이영희')).getByRole('button', { name: '철회' }));
    const dialog = within(screen.getByRole('alertdialog', { name: '제안을 철회할까요?' }));
    await user.click(dialog.getByRole('button', { name: '철회' }));

    expect(await screen.findByText('제안을 철회했어요')).toBeVisible();
    expect(sent.filter((request) => request.method === 'POST').map((r) => r.url)).toEqual([
      '/api/offers/61/cancel',
    ]);
    await waitFor(async () => {
      const canceled = within(await item('이영희'));
      expect(canceled.getByText('취소')).toBeVisible();
      expect(canceled.getByText('구인자 취소')).toBeVisible();
      expect(canceled.queryByRole('button', { name: '철회' })).not.toBeInTheDocument();
    });
  });

  it('[SEK-03] Given 좁은 화면 CANCELED 제안, When 항목을 그림, Then 버튼이 없다', async () => {
    stubScreen(true);
    enter(
      offersApi({
        items: [{ ...OFFERED, id: 62, status: 'CANCELED', canceledBy: 'POSTER' }],
      }),
    );
    await screen.findByRole('list', { name: DETAIL.title });
    const canceled = within(await item('이영희'));

    expect(canceled.getByText('구인자 취소')).toBeVisible();
    expect(canceled.queryByRole('button')).not.toBeInTheDocument();
  });

  it('[SEK-03] Given 넓은 화면 보낸 제안 탭, When 그림, Then 좁은 화면과 같은 목록이다', async () => {
    stubScreen(false);
    enter(offersApi());
    await row('이영희');

    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    expect(screen.getByRole('list', { name: DETAIL.title })).toBeVisible();
  });
});

describe('지원자 관리 보낸 제안 탭 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-03] Given 받은 보낸 제안 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(offersApi());
    await row('이영희');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(2));
    expect(await row('이영희')).toBeVisible();
  });
});
