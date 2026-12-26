import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { REPORT_CONTENT, withReportApi, type SentReport } from '../../testing/reports';
import {
  hasQuery,
  json,
  renderAt,
  type ApiHandler,
  type Session,
  queryAnyDialog,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';
import { jobSummaryOf, jobDetailOf, offerOf } from '../../testing/fixtures';

const POST = {
  blindedAt: null,
  id: 5,
  title: '사과 수확 경험 많아요',
  status: 'OPEN',
  regionCode: '47',
  regionName: '경북',
  workTypeCode: null,
  workTypeName: null,
  desiredWage: 120000,
  desiredWageType: 'DAILY',
  availableDates: ['2099-12-10', '2099-12-11', '2099-12-12'],
  availableDayCount: 3,
  firstAvailableDate: '2099-12-10',
  lastAvailableDate: '2099-12-12',
  inProgress: true,
  intro: '성실하게 일합니다.',
  mine: false,
  offerable: true,
  createdAt: '2099-12-01T09:40:00+09:00',
  seeker: {
    id: 7,
    name: '김철수',
    gradeCode: 'GOOD',
    avgRating: 4.7,
    completedCount: 15,
    noShowCount90d: 1,
  },
} satisfies components['schemas']['SeekerPostDetail'];

const JOB_A = {
  ...jobSummaryOf(),
  id: 101,
  title: '겹치는 공고',
  dailyWage: 110000,
  remainingHeadcount: 2,
  firstWorkDate: '2099-12-11',
  lastWorkDate: '2099-12-13',
  status: 'OPEN',
} satisfies components['schemas']['JobSummary'];
const JOB_B = {
  ...jobSummaryOf(),
  id: 102,
  title: '안 겹치는 공고',
  dailyWage: 100000,
  remainingHeadcount: 1,
  firstWorkDate: '2099-12-20',
  lastWorkDate: '2099-12-20',
  status: 'OPEN',
} satisfies components['schemas']['JobSummary'];
const WORK_DATES: Record<number, string[]> = {
  101: ['2099-12-11', '2099-12-12', '2099-12-13'],
  102: ['2099-12-20'],
};

const OVERLAP_101 = ['2099-12-11', '2099-12-12'];

const SLOT_DATES: Record<number, string[]> = {
  101: ['2099-12-11', '2099-12-12', '2099-12-13'],
  102: ['2099-12-20', '2099-12-21', '2099-12-22'],
};

function slotted(id: number, remainings: readonly number[]): Response {
  const workDates = SLOT_DATES[id] ?? [];
  return json(200, {
    ...jobDetailOf(),
    id,
    headcount: 3,
    workDates,
    dateSlots: workDates.map((workDate, index) => ({
      workDate,
      acceptedCount: 3 - (remainings[index] ?? 0),
      remaining: remainings[index] ?? 0,
    })),
  });
}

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

function detailApi(
  options: {
    post?: components['schemas']['SeekerPostDetail'] | Response;
    jobs?: components['schemas']['JobSummary'][];
    offer?: () => Response;
    sent?: Sent[];
    afterOffer?: components['schemas']['SeekerPostDetail'];
    jobDetail?: (id: number) => Response;
  } = {},
): ApiHandler {
  const { post = POST, jobs = [JOB_A, JOB_B], offer, sent = [], afterOffer, jobDetail } = options;
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url === '/api/seeker-posts/5') {
      const current = afterOffer !== undefined && sent.length > 0 ? afterOffer : post;
      return Promise.resolve(current instanceof Response ? current : json(200, current));
    }
    if (method === 'GET' && hasQuery(url, '/api/jobs/mine')) {
      return Promise.resolve(json(200, page(jobs)));
    }
    const jobId = /^\/api\/jobs\/(\d+)$/.exec(url)?.[1];
    if (method === 'GET' && jobId !== undefined) {
      if (jobDetail !== undefined) {
        return Promise.resolve(jobDetail(Number(jobId)));
      }
      return Promise.resolve(
        json(200, {
          ...jobDetailOf(),
          id: Number(jobId),
          headcount: 3,
          workDates: WORK_DATES[Number(jobId)],
          dateSlots: WORK_DATES[Number(jobId)].map((workDate) => ({
            workDate,
            acceptedCount: 0,
            remaining: 1,
          })),
        }),
      );
    }
    if (method === 'POST' && url === '/api/seeker-posts/5/offers' && offer !== undefined) {
      sent.push(request);
      return Promise.resolve(offer());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, session: Session = 'USER') {
  return renderAt({ path: '/seekers/5', session, routes: <AppRoutes />, handle });
}

async function openModal(user: ReturnType<typeof userEvent.setup>) {
  await user.click(await screen.findByRole('button', { name: '일 제안 보내기' }));
  return screen.findByRole('dialog');
}

function descriptionOf(radio: HTMLElement): HTMLElement {
  const id = radio.getAttribute('aria-describedby');
  const description = id === null ? null : document.getElementById(id);
  if (description === null) {
    throw new Error('공고 줄 설명이 없습니다.');
  }
  return description;
}

function failure(status: number, code: ErrorCode, message: string): () => Response {
  return () => json(status, { code, message, fieldErrors: [] });
}

describe('구직 글 상세 /seekers/:id', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-08] Given blindedAt이 있는 내 구직 글, When 구직 글 상세 렌더, Then "검토 중" 배지와 구직 글용 안내 설명이 보인다', async () => {
    enter(
      detailApi({
        post: { ...POST, mine: true, offerable: false, blindedAt: '2099-12-02T10:30:00+09:00' },
      }),
    );

    await screen.findByRole('heading', { name: POST.title });
    expect(screen.getByText('검토 중')).toBeVisible();
    expect(screen.getByText('신고가 접수되어 관리자가 검토하고 있어요.')).toBeVisible();
    expect(
      screen.getByText(
        '검토하는 동안 검색에 나오지 않고 새 제안을 받지 않아요. 문제가 없으면 다시 보여요.',
      ),
    ).toBeVisible();
  });

  it('[RPT-01] Given 구직 글 상세를 USER(작성자 아님)가 봄, When [신고하기]에서 제출, Then targetId=작성자 id와 seekerPostId가 요청에 들어가고 토스트 "신고를 접수했어요"가 뜬다', async () => {
    const user = userEvent.setup();
    const sent: SentReport[] = [];
    enter(withReportApi(detailApi(), sent));

    await user.click(await screen.findByRole('button', { name: '신고하기' }));
    const dialog = within(await screen.findByRole('dialog'));
    await user.click(await dialog.findByRole('combobox', { name: '사유 유형' }));
    await user.click(await screen.findByRole('option', { name: '부적절한 글' }));
    await user.type(dialog.getByLabelText('신고 내용'), REPORT_CONTENT);
    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    expect(await screen.findByText('신고를 접수했어요')).toBeVisible();
    expect(sent.map(({ body }) => body)).toEqual([
      { targetId: 7, seekerPostId: 5, reasonType: 'BAD_POST', content: REPORT_CONTENT },
    ]);
  });

  it.each([
    ['작성자', 'USER', { ...POST, mine: true, offerable: false }],
    ['관리자', 'ADMIN', POST],
  ] as const)(
    '[RPT-01] Given 구직 글 상세를 %s이 봄, When 화면을 그림, Then [신고하기]가 없다',
    async (_label, session, post) => {
      enter(detailApi({ post }), session);

      await screen.findByRole('heading', { name: POST.title });
      expect(screen.queryByRole('button', { name: '신고하기' })).toBeNull();
    },
  );

  it('[RPT-01] Given 구직 글 상세를 비로그인이 봄, When 화면을 그림, Then [신고하기]가 없다', async () => {
    enter(detailApi(), 'guest');

    await screen.findByLabelText('이메일');
    expect(screen.queryByRole('button', { name: '신고하기' })).toBeNull();
  });

  it('[SEK-02] Given inProgress가 false인 OPEN 글, When 상세, Then "날짜가 모두 지난 구직 글이에요." 안내가 보이고 [일 제안 보내기]가 없다', async () => {
    enter(detailApi({ post: { ...POST, inProgress: false, offerable: false } }));

    expect(await screen.findByText('날짜가 모두 지난 구직 글이에요.')).toBeVisible();
    expect(screen.queryByRole('button', { name: '일 제안 보내기' })).not.toBeInTheDocument();
  });

  it('[SEK-02] Given 서버 404, When 상세 진입, Then 없는 페이지 화면이다', async () => {
    enter(detailApi({ post: failure(404, 'NOT_FOUND', '없는 글입니다.')() }));

    expect(await screen.findByRole('heading', { name: '페이지를 찾을 수 없어요.' })).toBeVisible();
  });

  it('[SEK-02] Given mine true인 OPEN 글, When 상세, Then [수정]·[마감]이 보이고 [일 제안 보내기]는 없다', async () => {
    enter(detailApi({ post: { ...POST, mine: true, offerable: false } }));

    expect(await screen.findByRole('link', { name: '수정' })).toHaveAttribute(
      'href',
      '/seekers/5/edit',
    );
    expect(screen.getByRole('button', { name: '마감' })).toBeVisible();
    expect(screen.queryByRole('button', { name: '일 제안 보내기' })).not.toBeInTheDocument();
  });

  it('[SEK-02] Given ADMIN, When 구직 글 상세, Then 구직자 이름이 /admin/members/:id로 연결된다', async () => {
    enter(detailApi(), 'ADMIN');

    expect(await screen.findByRole('link', { name: '김철수' })).toHaveAttribute(
      'href',
      '/admin/members/7',
    );
  });

  it('[SEK-02] Given 구직 글, When 상세, Then 본문과 구직자 요약이 보인다', async () => {
    enter(detailApi({ post: { ...POST, workTypeName: null } }));

    expect(await screen.findByRole('heading', { name: POST.title })).toBeVisible();
    expect(screen.queryByText('게시중')).not.toBeInTheDocument();
    expect(screen.getByText('희망 일당')).toBeVisible();
    expect(screen.getByText(/작업 무관/)).toBeVisible();
    expect(screen.getByText('성실하게 일합니다.')).toBeVisible();
    const days = within(screen.getByRole('list', { name: '일할 수 있는 날' }));
    expect(days.getByText('12월 11일 금요일')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '김철수' })).toHaveAttribute('href', '/members/7');
    expect(screen.getByText('우수')).toBeVisible();
    const seeker = within(screen.getByRole('region', { name: '구직자' }));
    expect(seeker.getByText('4.7')).toBeVisible();
    expect(seeker.getByText('15번')).toBeVisible();
    expect(seeker.getByText('1번')).toBeVisible();
  });

  it('[SEK-02] Given 희망 시급 12,000원인 구직 글, When 상세, Then "희망 시급"과 금액이 보인다', async () => {
    enter(detailApi({ post: { ...POST, desiredWage: 12000, desiredWageType: 'HOURLY' } }));

    expect(await screen.findByText('희망 시급')).toBeVisible();
    expect(screen.getByText('12,000원')).toBeVisible();
    expect(screen.queryByText('희망 일당')).not.toBeInTheDocument();
  });

  it('[SEK-03] Given 시급 공고, When 일 제안 창을 엶, Then 제목에 이름이 있고 공고 줄에 시급이 보인다', async () => {
    const user = userEvent.setup();
    enter(detailApi({ jobs: [{ ...JOB_A, hourlyWage: 13000, workMinutes: 480 }] }));

    const dialog = await openModal(user);

    expect(dialog).toHaveAccessibleName('김철수님께 일 제안');
    expect(await within(dialog).findByText('시급 13,000원')).toBeVisible();
    expect(within(dialog).getByText('12월 11일 ~ 12월 13일')).toBeVisible();
    expect(within(dialog).getByText('2자리 남음')).toBeVisible();
  });

  it('[SEK-03] Given offerable true인 상세, When [일 제안 보내기], Then 내 OPEN 공고가 라디오로 보이고 공고마다 "겹치는 날 {n}일 / 작업일 {m}일"이 계산되어 보인다', async () => {
    const user = userEvent.setup();
    enter(detailApi());

    const dialog = within(await openModal(user));

    expect(await dialog.findByRole('radio', { name: /^겹치는 공고/ })).toBeVisible();
    expect(await dialog.findByText('겹치는 날 2일 / 작업일 3일')).toBeVisible();
    expect(await dialog.findByText('겹치는 날 0일 / 작업일 1일')).toBeVisible();
    expect(dialog.getAllByRole('radio')).toHaveLength(2);
  });

  it('[SEK-03] Given 제안 모달에서 공고를 고름, When 구직 글 날짜와 겹치는 작업일이 있음, Then 그 날짜만 처음 골라져 있고 마감한 날짜는 비활성이다', async () => {
    const user = userEvent.setup();
    enter(detailApi({ jobDetail: (id) => slotted(id, [2, 1, 0]) }));
    const dialog = within(await openModal(user));

    await user.click(await dialog.findByRole('radio', { name: /^겹치는 공고/ }));

    const first = await dialog.findByRole('checkbox', {
      name: /^12월 11일 금요일, 일할 수 있는 날/,
    });
    expect(first).toBeChecked();
    expect(
      dialog.getByRole('checkbox', { name: /^12월 12일 토요일, 일할 수 있는 날/ }),
    ).toBeChecked();
    const full = dialog.getByRole('checkbox', { name: /^12월 13일 일요일, 마감/ });
    expect(full).toHaveAttribute('aria-disabled', 'true');
    expect(full).not.toBeChecked();
    expect(dialog.getAllByText('일할 수 있는 날')).toHaveLength(2);
  });

  it('[SEK-03] Given 제안 모달에서 공고를 고름, When 겹치는 날이 없음, Then 마감하지 않은 날짜가 모두 골라져 있다', async () => {
    const user = userEvent.setup();
    enter(detailApi({ jobDetail: (id) => slotted(id, [1, 0, 2]) }));
    const dialog = within(await openModal(user));

    await user.click(await dialog.findByRole('radio', { name: /안 겹치는 공고/ }));

    expect(
      await dialog.findByRole('checkbox', { name: /^12월 20일 일요일, 1자리 남음/ }),
    ).toBeChecked();
    expect(dialog.getByRole('checkbox', { name: /^12월 21일 월요일, 마감/ })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(dialog.getByRole('checkbox', { name: /^12월 22일 화요일, 2자리 남음/ })).toBeChecked();
  });

  it('[SEK-03] Given 날짜를 하나도 고르지 않음, When 화면, Then [제안 보내기]가 비활성이다. 날짜를 고르고 보내면 본문에 jobPostId와 workDates가 들어간다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(
      detailApi({
        sent,
        offer: () => json(201, offerOf()),
        jobDetail: (id) => slotted(id, [1, 1, 1]),
      }),
    );
    const dialog = within(await openModal(user));
    await user.click(await dialog.findByRole('radio', { name: /^겹치는 공고/ }));

    await user.click(await dialog.findByRole('checkbox', { name: /^12월 11일/ }));
    await user.click(dialog.getByRole('checkbox', { name: /^12월 12일/ }));

    expect(dialog.getByRole('button', { name: '제안 보내기' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(sent).toEqual([]);

    await user.click(dialog.getByRole('checkbox', { name: /^12월 13일/ }));
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({ jobPostId: 101, workDates: ['2099-12-13'] });
  });

  it('[SEK-07] Given 구직 글 상세의 일 제안 모달, When 열고 보냄, Then 기존과 같이 `POST /api/seeker-posts/{id}/offers`로 간다 (Vitest, MSW)', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent, offer: () => json(201, offerOf()) }));
    const dialog = within(await openModal(user));

    await user.click(await dialog.findByRole('radio', { name: /^겹치는 공고/ }));
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.method).toBe('POST');
    expect(sent[0]?.url).toBe('/api/seeker-posts/5/offers');
    expect(
      await screen.findByText('일을 제안했어요. 작업자가 응답하면 알림이 와요.'),
    ).toBeVisible();
  });

  it('[SEK-03] Given 겹치는 날이 0인 공고, When 고르고 [제안 보내기], Then 막지 않고 본문이 { jobPostId, message? }다. 성공하면 모달이 닫히고 토스트가 보인다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent, offer: () => json(201, offerOf()) }));
    const dialog = within(await openModal(user));

    await user.click(await dialog.findByRole('radio', { name: /안 겹치는 공고/ }));
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    expect(
      await screen.findByText('일을 제안했어요. 작업자가 응답하면 알림이 와요.'),
    ).toBeVisible();
    expect(queryAnyDialog()).not.toBeInTheDocument();
    expect(sent.map((request) => request.body)).toEqual([
      { jobPostId: 102, workDates: WORK_DATES[102] },
    ]);
  });

  it('[SEK-03] Given 모든 요청이 네트워크 오류, When 남길 말을 넣고 [제안 보내기], Then 상세 다시 받기가 실패해도 모달과 남길 말이 그대로다', async () => {
    const user = userEvent.setup();
    let offline = false;
    const online = detailApi({ offer: () => json(201, offerOf()) });
    enter((request) =>
      offline && request.url !== '/api/members/me'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : online(request),
    );
    const dialog = within(await openModal(user));

    await user.click(await dialog.findByRole('radio', { name: /^겹치는 공고/ }));
    await user.type(dialog.getByLabelText('남길 말'), '함께 일해요');
    offline = true;
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    await waitFor(
      () =>
        expect(
          within(screen.getByRole('dialog')).getByRole('button', { name: '제안 보내기' }),
        ).not.toHaveAttribute('aria-busy'),
      { timeout: 4000 },
    );
    expect(within(screen.getByRole('dialog')).getByLabelText('남길 말')).toHaveValue('함께 일해요');
  });

  it('[SEK-03] Given 남길 말을 입력, When 제안, Then 본문에 message가 담긴다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent, offer: () => json(201, offerOf()) }));
    const dialog = within(await openModal(user));

    await user.click(await dialog.findByRole('radio', { name: /^겹치는 공고/ }));
    await user.type(dialog.getByLabelText('남길 말'), '함께 일해요');
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({
      jobPostId: 101,
      workDates: OVERLAP_101,
      message: '함께 일해요',
    });
  });

  it.each([
    ['DUPLICATE', '이미 제안한 공고예요.'],
    ['BLOCKED', '차단 관계라 제안할 수 없어요.'],
    ['HEADCOUNT_FULL', '모집 인원이 가득 찼어요.'],
    ['INVALID_STATE', '제안할 수 없는 상태예요.'],
  ] as const)(
    '[SEK-03] Given 서버 409 %s, When 제안, Then 모달 안에 서버 message가 보이고 모달이 열려 있다',
    async (code, message) => {
      const user = userEvent.setup();
      enter(detailApi({ offer: failure(409, code, message) }));
      const dialog = within(await openModal(user));

      await user.click(await dialog.findByRole('radio', { name: /^겹치는 공고/ }));
      await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

      expect(await dialog.findByText(message)).toBeVisible();
      expect(screen.getByRole('dialog')).toBeVisible();
    },
  );

  it('[SEK-03] Given 고른 날짜 하나가 그사이 마감됨, When 제안이 409 HEADCOUNT_FULL, Then 공고를 다시 받아 그 날짜를 선택에서 빼고 남은 날짜로 다시 보낼 수 있다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(
      detailApi({
        sent,
        offer: () =>
          sent.length === 1
            ? failure(409, 'HEADCOUNT_FULL', '모집 인원이 가득 찼어요.')()
            : json(201, offerOf()),
        jobDetail: (id) => slotted(id, sent.length === 0 ? [1, 1, 1] : [0, 1, 1]),
      }),
    );
    const dialog = within(await openModal(user));
    await user.click(await dialog.findByRole('radio', { name: /^겹치는 공고/ }));
    expect(await dialog.findByRole('checkbox', { name: /^12월 11일/ })).toBeChecked();

    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    expect(await dialog.findByText('모집 인원이 가득 찼어요.')).toBeVisible();
    expect(dialog.getByRole('checkbox', { name: /^12월 11일.*마감/ })).not.toBeChecked();
    expect(dialog.getByRole('checkbox', { name: /^12월 12일/ })).toBeChecked();

    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));
    await waitFor(() => expect(sent).toHaveLength(2));
    expect(sent[1]?.body).toEqual({ jobPostId: 101, workDates: ['2099-12-12'] });
  });

  it('[SEK-03] Given 서버 409 INVALID_STATE이고 다시 조회한 상세가 offerable false, When 제안, Then 모달 안에 서버 message가 그대로 보인다', async () => {
    const user = userEvent.setup();
    const message = '제안할 수 없는 상태예요.';
    enter(
      detailApi({
        sent: [],
        offer: failure(409, 'INVALID_STATE', message),
        afterOffer: { ...POST, inProgress: false, offerable: false },
      }),
    );
    const dialog = within(await openModal(user));

    await user.click(await dialog.findByRole('radio', { name: /^겹치는 공고/ }));
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    expect(await dialog.findByText(message)).toBeVisible();
    await screen.findByText('날짜가 모두 지난 구직 글이에요.');
    expect(screen.getByRole('dialog')).toBeVisible();
    expect(within(screen.getByRole('dialog')).getByText(message)).toBeVisible();
  });

  it('[SEK-03] Given 한 공고의 GET /api/jobs/{id}가 500, When 모달, Then 그 공고 줄에 영역 오류와 [다시 시도]가 보인다', async () => {
    const user = userEvent.setup();
    enter(
      detailApi({
        jobDetail: (id) =>
          id === 101
            ? json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] })
            : json(200, {
                ...jobDetailOf(),
                id,
                headcount: 3,
                workDates: WORK_DATES[id],
                dateSlots: WORK_DATES[id].map((workDate) => ({
                  workDate,
                  acceptedCount: 0,
                  remaining: 1,
                })),
              }),
      }),
    );
    const dialog = within(await openModal(user));

    const row = descriptionOf(await dialog.findByRole('radio', { name: /^겹치는 공고/ }));
    expect(
      await within(row).findByRole('button', { name: '다시 시도' }, { timeout: 3000 }),
    ).toBeVisible();
    expect(await dialog.findByText('겹치는 날 0일 / 작업일 1일')).toBeVisible();
  });

  it('[SEK-03] Given 고른 공고의 상세가 실패한 상태, When 모달, Then [제안 보내기]는 비활성이고 요청이 없으며 다시 불러오면 모든 열린 날짜로 보낼 수 있다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    let broken = true;
    enter(
      detailApi({
        sent,
        offer: () => json(201, offerOf()),
        jobDetail: (id) =>
          id === 101 && broken
            ? json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] })
            : json(200, {
                ...jobDetailOf(),
                id,
                headcount: 3,
                workDates: WORK_DATES[id],
                dateSlots: WORK_DATES[id].map((workDate) => ({
                  workDate,
                  acceptedCount: 0,
                  remaining: 1,
                })),
              }),
      }),
    );
    const dialog = within(await openModal(user));
    const radio = await dialog.findByRole('radio', { name: /^겹치는 공고/ });
    const row = descriptionOf(radio);

    await user.click(radio);
    const retry = await within(row).findByRole('button', { name: '다시 시도' }, { timeout: 3000 });

    expect(dialog.getByRole('button', { name: '제안 보내기' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(sent).toEqual([]);

    broken = false;
    await user.click(retry);
    await waitFor(() =>
      expect(dialog.getByRole('button', { name: '제안 보내기' })).not.toHaveAttribute(
        'aria-disabled',
        'true',
      ),
    );
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({ jobPostId: 101, workDates: OVERLAP_101 });
  });

  it('[SEK-03] Given 내 OPEN 공고가 0건, When 모달, Then 안내와 [공고 등록] 링크가 보이고 [제안 보내기]가 비활성이다', async () => {
    const user = userEvent.setup();
    enter(detailApi({ jobs: [] }));
    const dialog = within(await openModal(user));

    expect(await dialog.findByText('제안하려면 모집중인 공고가 있어야 해요.')).toBeVisible();
    expect(dialog.getByRole('link', { name: '공고 등록' })).toHaveAttribute('href', '/jobs/new');
    expect(dialog.getByRole('button', { name: '제안 보내기' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it('[SEK-03] Given message 201자, When 제출, Then 5절 문구가 보이고 요청을 보내지 않는다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(detailApi({ sent, offer: () => json(201, offerOf()) }));
    const dialog = within(await openModal(user));

    await user.click(await dialog.findByRole('radio', { name: /^겹치는 공고/ }));
    await user.click(dialog.getByLabelText('남길 말'));
    await user.paste('가'.repeat(201));
    await user.click(dialog.getByRole('button', { name: '제안 보내기' }));

    expect(await dialog.findByText('남길 말은 200자 이하로 입력해 주세요.')).toBeVisible();
    expect(sent).toHaveLength(0);
  });
});

describe('구직 글 상세 /seekers/:id 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-02] Given 받은 구직 글, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(detailApi());
    await screen.findByRole('heading', { name: POST.title });

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByRole('heading', { name: POST.title })).toBeVisible();
  });
});
