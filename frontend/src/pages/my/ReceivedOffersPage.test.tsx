import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { stubScreen } from '../../testing/media';
import { hasQuery, json, renderAt, requestsOf, type ApiHandler } from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';

const JOB = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  status: 'OPEN',
  regionCode: '47',
  regionName: '경북',
  firstWorkDate: '2099-12-10',
  lastWorkDate: '2099-12-14',
  startTime: '08:00',
  restMinutes: 0,
  workDates: ['2099-12-10', '2099-12-12'],
  dailyWage: 120000,
  remainingHeadcount: 2,
} satisfies components['schemas']['JobOfferJob'];

const POSTER = {
  id: 7,
  name: '김농부',
  gradeCode: 'GOOD',
  avgRating: 4.6,
  completedCount: 12,
} satisfies components['schemas']['JobOfferPoster'];

const OFFERED = {
  id: 61,
  seekerPostId: 5,
  status: 'OFFERED',
  acceptable: true,
  message: '와 주세요.',
  workDates: ['2099-12-10', '2099-12-12'],
  offeredAt: '2099-12-02T10:15:00+09:00',
  job: JOB,
  poster: POSTER,
  worker: null,
} satisfies components['schemas']['JobOfferItem'];

const BLOCKED = {
  ...OFFERED,
  id: 62,
  acceptable: false,
  job: { ...JOB, id: 102, title: '배 수확' },
} satisfies components['schemas']['JobOfferItem'];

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

function offersApi({
  items = [OFFERED],
  afterAccept,
  accept = () => json(200, { ...OFFERED, status: 'ACCEPTED' }),
  sent = [],
}: {
  items?: readonly components['schemas']['JobOfferItem'][];
  afterAccept?: readonly components['schemas']['JobOfferItem'][];
  accept?: () => Response;
  sent?: Sent[];
} = {}): ApiHandler {
  let answered = false;
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && hasQuery(url, '/api/offers/received')) {
      sent.push(request);
      return Promise.resolve(json(200, page(answered && afterAccept ? afterAccept : items)));
    }
    if (method === 'POST' && /^\/api\/offers\/\d+\/(accept|decline)$/.test(url)) {
      sent.push(request);
      answered = true;
      return Promise.resolve(url.endsWith('/accept') ? accept() : json(200, OFFERED));
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/my/offers') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

async function row(title: string): Promise<HTMLElement> {
  const link = await screen.findByRole('link', { name: title });
  const card = link.closest('li');
  if (card === null) {
    throw new Error(`${title} 행이 없습니다.`);
  }
  return card;
}

describe('받은 제안 /my/offers', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-04] Given OFFERED 제안(acceptable true), When [수락] 모달 확인, Then 수락 요청 후 토스트와 ACCEPTED 행과 [내 지원에서 보기]가 보인다', async () => {
    const sent: Sent[] = [];
    enter(
      offersApi({
        sent,
        afterAccept: [{ ...OFFERED, status: 'ACCEPTED', acceptable: false }],
      }),
    );
    const user = userEvent.setup();
    await user.click(within(await row(JOB.title)).getByRole('button', { name: '수락' }));
    await user.click(
      within(screen.getByRole('alertdialog', { name: '이 제안을 수락할까요?' })).getByRole(
        'button',
        {
          name: '수락',
        },
      ),
    );

    expect(await screen.findByText('제안을 수락했어요. 근무가 확정됐어요.')).toBeVisible();
    expect(sent.filter((request) => request.method === 'POST').map((r) => r.url)).toEqual([
      '/api/offers/61/accept',
    ]);
    const cells = within(await row(JOB.title));
    await waitFor(() => expect(cells.getByText('수락')).toBeVisible());
    expect(cells.getByRole('link', { name: '내 지원에서 보기' })).toHaveAttribute(
      'href',
      '/my/applications',
    );
    expect(cells.queryByRole('button', { name: '수락' })).not.toBeInTheDocument();
  });

  it('[SEK-04] Given acceptable false인 OFFERED 제안, When 목록, Then [수락]이 비활성이고 "지금은 수락할 수 없어요."가 보인다', async () => {
    enter(offersApi({ items: [BLOCKED] }));
    const cells = within(await row('배 수확'));

    expect(cells.getByRole('button', { name: '수락' })).toHaveAttribute('aria-disabled', 'true');
    expect(cells.getByText('지금은 수락할 수 없어요.')).toBeVisible();
  });

  it.each([
    ['HEADCOUNT_FULL', '이 공고는 모집 인원이 모두 찼어요.'],
    ['SCHEDULE_CONFLICT', '이미 수락한 다른 근무와 날짜가 겹쳐요.'],
    ['DUPLICATE', '이미 이 공고에 지원했어요. 지원을 취소한 뒤 제안을 수락해 주세요.'],
    ['INVALID_STATE', '이 공고는 이미 근무가 시작돼 수락할 수 없어요.'],
  ] as const)(
    '[SEK-04] Given 서버 409 %s, When 수락, Then 서버 message 토스트 후 목록을 다시 조회한다',
    async (code, message) => {
      const fetchMock = enter(
        offersApi({ accept: () => json(409, { code, message, fieldErrors: [] }) }),
      ).fetchMock;
      const user = userEvent.setup();
      await user.click(within(await row(JOB.title)).getByRole('button', { name: '수락' }));
      await user.click(
        within(screen.getByRole('alertdialog')).getByRole('button', { name: '수락' }),
      );

      expect(await screen.findByText(message)).toBeVisible();
      await waitFor(() =>
        expect(
          requestsOf(fetchMock).filter((r) => r.startsWith('GET /api/offers/received?')),
        ).toHaveLength(2),
      );
    },
  );

  it('[SEK-04] Given OFFERED 제안, When [거절] 모달 확인, Then 거절 요청 후 토스트 "제안을 거절했어요"다', async () => {
    const sent: Sent[] = [];
    enter(offersApi({ sent }));
    const user = userEvent.setup();
    await user.click(within(await row(JOB.title)).getByRole('button', { name: '거절' }));
    const dialog = within(screen.getByRole('alertdialog', { name: '이 제안을 거절할까요?' }));
    expect(dialog.getByText('거절하면 이 공고로는 다시 제안을 받지 않아요.')).toBeVisible();
    await user.click(dialog.getByRole('button', { name: '거절' }));

    expect(await screen.findByText('제안을 거절했어요')).toBeVisible();
    expect(sent.filter((request) => request.method === 'POST').map((r) => r.url)).toEqual([
      '/api/offers/61/decline',
    ]);
  });

  it('[SEK-04] Given 수락 모달, When 열림, Then 본문에 제안한 날짜가 M/d로 들어 있고 근로계약서 안내가 보인다', async () => {
    enter(offersApi({ items: [{ ...OFFERED, workDates: ['2099-12-12'] }] }));
    const user = userEvent.setup();
    await user.click(within(await row(JOB.title)).getByRole('button', { name: '수락' }));

    const dialog = screen.getByRole('alertdialog');
    expect(dialog).toHaveAccessibleDescription(
      '12/12 근무가 바로 확정돼요. 확정되면 내 지원에서 구인자 연락처를 볼 수 있어요. 근로계약서는 일을 시작하기 전에 두 분이 직접 작성해 주세요.',
    );
  });

  it('[SEK-04] Given acceptable true인 OFFERED 제안, When 수락 모달에서 수락, Then 토스트 "제안을 수락했어요. 근무가 확정됐어요."가 뜬다', async () => {
    enter(offersApi());
    const user = userEvent.setup();
    await user.click(within(await row(JOB.title)).getByRole('button', { name: '수락' }));
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '수락' }));

    expect(await screen.findByText('제안을 수락했어요. 근무가 확정됐어요.')).toBeVisible();
  });

  it('[SEK-04] Given 제안한 날짜가 공고의 작업일 전체와 다름, When 렌더, Then 제안한 날짜와 전체 작업일이 보인다. 같으면 전체 작업일은 없다', async () => {
    enter(
      offersApi({
        items: [
          { ...OFFERED, workDates: ['2099-12-10'] },
          { ...OFFERED, id: 62, job: { ...JOB, id: 102, title: '배 수확' } },
        ],
      }),
    );
    const partial = within(await row(JOB.title));
    const whole = within(await row('배 수확'));

    expect(partial.getByText('제안한 날짜 12/10')).toBeVisible();
    expect(partial.getByText('전체 작업일 12/10, 12/12')).toBeVisible();
    expect(whole.getByText('제안한 날짜 12/10, 12/12')).toBeVisible();
    expect(whole.queryByText(/전체 작업일/)).not.toBeInTheDocument();
  });

  it('[SEK-07] Given `seekerPostId`가 없는 받은 제안, When `/my/offers` 렌더, Then 행이 깨지지 않고 [수락]·[거절]이 보인다 (Vitest, MSW)', async () => {
    enter(offersApi({ items: [{ ...OFFERED, seekerPostId: null }] }));
    const cells = within(await row(JOB.title));

    expect(cells.getByRole('link', { name: JOB.title })).toHaveAttribute('href', '/jobs/101');
    expect(cells.getByRole('button', { name: '수락' })).toBeVisible();
    expect(cells.getByRole('button', { name: '거절' })).toBeVisible();
  });

  it('[SEK-03] Given 받은 제안 0건, When 목록, Then 빈 상태 문구가 보인다', async () => {
    enter(offersApi({ items: [] }));

    expect(await screen.findByText('받은 제안이 없어요.')).toBeVisible();
  });

  it('[SEK-03] Given 받은 제안, When 렌더, Then 공고·구인자·메시지·상태 배지가 보인다', async () => {
    enter(offersApi());
    const cells = within(await row(JOB.title));

    expect(cells.getByRole('link', { name: JOB.title })).toHaveAttribute('href', '/jobs/101');
    expect(cells.getByText('김농부')).toBeVisible();
    expect(cells.getByText('와 주세요.')).toBeVisible();
    expect(cells.getByText('응답 대기')).toBeVisible();
    expect(cells.getByText('120,000원', { exact: false })).toHaveTextContent('일당 120,000원');
  });

  it('(ID 없음) Given 받은 제안, When "응답 대기" 칩을 누름, Then URL이 status=OFFERED이고 page가 지워지며 그 칩이 눌린 상태다', async () => {
    const user = userEvent.setup();
    const { visited } = enter(offersApi(), '/my/offers?page=2');
    await row(JOB.title);
    const filter = within(screen.getByRole('group', { name: '상태' }));
    expect(filter.getByRole('button', { name: '전체' })).toHaveAttribute('aria-pressed', 'true');

    await user.click(filter.getByRole('button', { name: '응답 대기' }));

    await waitFor(() => expect(visited.at(-1)).toBe('/my/offers?status=OFFERED'));
    expect(filter.getByRole('button', { name: '응답 대기' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
  });
});

describe('받은 제안 /my/offers 좁은 화면', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function item(title: string): Promise<HTMLElement> {
    const link = await screen.findByRole('link', { name: title });
    const li = link.closest('li');
    if (li === null) {
      throw new Error(`${title} 항목이 없습니다.`);
    }
    return li;
  }

  it('[SEK-03] Given 좁은 화면, When 받은 제안을 그림, Then 표가 없고 "받은 제안" 목록 항목에 값과 받은 시각이 보인다', async () => {
    stubScreen(true);
    enter(offersApi());
    await screen.findByRole('list', { name: '받은 제안' });

    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    const cells = within(await item(JOB.title));
    expect(cells.getByRole('link', { name: JOB.title })).toHaveAttribute('href', '/jobs/101');
    expect(cells.getByText('응답 대기')).toBeVisible();
    expect(cells.getByText('120,000원', { exact: false })).toHaveTextContent('일당 120,000원');
    expect(cells.getByText('제안한 날짜 12/10, 12/12')).toBeVisible();
    expect(cells.getByText('경북')).toBeVisible();
    expect(cells.getByText('4.6')).toHaveTextContent('평점 4.6');
    expect(cells.getByText('김농부')).toBeVisible();
    expect(cells.getByText('우수')).toBeVisible();
    expect(cells.getByText('와 주세요.')).toBeVisible();
    expect(cells.getByText('2099-12-02 10:15에 받음')).toBeVisible();
  });

  it('[SEK-04] Given 좁은 화면 OFFERED 제안, When [수락]을 확인, Then 수락 요청과 토스트 뒤 ACCEPTED 항목이 된다', async () => {
    stubScreen(true);
    const sent: Sent[] = [];
    enter(
      offersApi({
        sent,
        afterAccept: [{ ...OFFERED, status: 'ACCEPTED', acceptable: false }],
      }),
    );
    const user = userEvent.setup();
    await screen.findByRole('list', { name: '받은 제안' });

    await user.click(within(await item(JOB.title)).getByRole('button', { name: '수락' }));
    const dialog = within(screen.getByRole('alertdialog', { name: '이 제안을 수락할까요?' }));
    await user.click(dialog.getByRole('button', { name: '수락' }));

    expect(await screen.findByText('제안을 수락했어요. 근무가 확정됐어요.')).toBeVisible();
    expect(sent.filter((request) => request.method === 'POST').map((r) => r.url)).toEqual([
      '/api/offers/61/accept',
    ]);
    await waitFor(async () =>
      expect(within(await item(JOB.title)).getByText('수락')).toBeVisible(),
    );
    const accepted = within(await item(JOB.title));
    expect(accepted.getByRole('link', { name: '내 지원에서 보기' })).toHaveAttribute(
      'href',
      '/my/applications',
    );
    expect(accepted.queryByRole('button', { name: '수락' })).not.toBeInTheDocument();
  });

  it('[SEK-04] Given 좁은 화면 거절된 제안, When 항목을 그림, Then 버튼이 없다', async () => {
    stubScreen(true);
    enter(
      offersApi({
        items: [
          { ...OFFERED, id: 63, status: 'DECLINED', job: { ...JOB, id: 103, title: '거절 공고' } },
        ],
      }),
    );
    await screen.findByRole('list', { name: '받은 제안' });

    expect(within(await item('거절 공고')).queryByRole('button')).not.toBeInTheDocument();
  });

  it('[SEK-03] Given 넓은 화면, When 받은 제안을 그림, Then 좁은 화면과 같은 목록이고 표가 없다', async () => {
    stubScreen(false);
    enter(offersApi());
    await row(JOB.title);

    expect(screen.getByRole('list', { name: '받은 제안' })).toBeVisible();
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
  });
});

describe('받은 제안 /my/offers 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-03] Given 받은 제안 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(offersApi());
    await row(JOB.title);

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(await row(JOB.title)).toBeVisible();
  });
});
