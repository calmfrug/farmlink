import {
  act,
  screen,
  waitFor,
  within,
  type BoundFunctions,
  type queries,
} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { meQueryKey } from '../../api/queryClient';
import { AppRoutes } from '../../routes/AppRoutes';
import { stubScreen } from '../../testing/media';
import {
  hasQuery,
  json,
  memberOf,
  renderAt,
  requestsOf,
  type ApiHandler,
  type ApiRequest,
  queryAnyDialog,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';

const JOB = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  status: 'OPEN',
  firstWorkDate: '2099-12-10',
  lastWorkDate: '2099-12-14',
  startTime: '08:00',
  restMinutes: 0,
  regionName: '경북',
  dailyWage: 120000,
} satisfies components['schemas']['ApplicationJobSummary'];

const APPLIED = {
  id: 30,
  status: 'APPLIED',
  canceledBy: null,
  appliedAt: '2099-12-02T10:15:00+09:00',
  job: JOB,
  poster: { id: 7, name: '김농부', phone: null },
  applicant: null,
  workDates: ['2099-12-10'],
  reviewable: false,
  myReviewWritten: false,
} satisfies components['schemas']['ApplicationItem'];

const ACCEPTED = {
  ...APPLIED,
  id: 31,
  status: 'ACCEPTED',
  job: { ...JOB, id: 102, title: '배 수확 일손' },
  poster: { id: 8, name: '박과수', phone: '010-0000-0008' },
  workDates: ['2099-12-10', '2099-12-12', '2099-12-14'],
} satisfies components['schemas']['ApplicationItem'];

const AWAITING_POSTER =
  '구인자가 지난 근무의 출근을 아직 처리하지 않아 취소할 수 없어요. 처리된 뒤에 취소해 주세요.';
const INVALID_STATE = '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.';

type Sent = { method: string; url: string; body: unknown };

const SCHEDULES = [
  {
    id: 501,
    applicationId: 31,
    workDate: '2099-12-10',
    attendance: 'ATTENDED',
    checkedBy: 'POSTER',
    checkedAt: '2099-12-10T18:00:00+09:00',
    noShowFrom: '2099-12-10T09:00:00+09:00',
    checkinAvailable: false,
    codeInputAvailable: false,
    disputable: false,
  },
  {
    id: 502,
    applicationId: 31,
    workDate: '2099-12-12',
    attendance: 'NO_SHOW',
    checkedBy: 'SYSTEM',
    checkedAt: '2099-12-15T00:00:00+09:00',
    noShowFrom: '2099-12-12T09:00:00+09:00',
    checkinAvailable: false,
    codeInputAvailable: false,
    disputable: false,
  },
  {
    id: 503,
    applicationId: 31,
    workDate: '2099-12-14',
    attendance: 'PENDING',
    checkedBy: null,
    checkedAt: null,
    noShowFrom: '2099-12-14T09:00:00+09:00',
    checkinAvailable: false,
    codeInputAvailable: false,
    disputable: false,
  },
] satisfies components['schemas']['ScheduleItem'][];

function page<T>(content: readonly T[]) {
  return {
    content: [...content],
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
  };
}

function myApi({
  items = [APPLIED, ACCEPTED],
  cancel = () => json(200, { ...APPLIED, status: 'CANCELED' }),
  listAfterCancel,
  sent = [],
}: {
  items?: readonly components['schemas']['ApplicationItem'][];
  cancel?: () => Response;
  listAfterCancel?: components['schemas']['PageResponseApplicationItem'];
  sent?: Sent[];
} = {}): ApiHandler {
  let canceled = false;
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && hasQuery(url, '/api/applications/mine')) {
      sent.push(request);
      return Promise.resolve(
        json(200, canceled && listAfterCancel !== undefined ? listAfterCancel : page(items)),
      );
    }
    if (method === 'GET' && url === '/api/applications/mine/today') {
      return Promise.resolve(json(200, { application: null }));
    }
    if (method === 'GET' && url === '/api/applications/31/schedules') {
      sent.push(request);
      return Promise.resolve(json(200, SCHEDULES));
    }
    if (method === 'POST' && url === '/api/applications/30/cancel') {
      sent.push(request);
      canceled = true;
      return Promise.resolve(cancel());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/my/applications') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

async function row(title: string): Promise<HTMLElement> {
  const link = await screen.findByRole('link', { name: title });
  return itemOf(link);
}

function itemOf(cell: HTMLElement): HTMLElement {
  const item = cell.closest('li');
  if (item === null) {
    throw new Error(`${cell.textContent} 항목이 없습니다.`);
  }
  return item;
}

describe('내 지원 /my/applications 표시', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  function today(date: string) {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(`${date}T03:00:00Z`));
  }

  it('[APP-07] Given 내 지원에 responseDeadline 2026-05-04인 APPLIED 지원(오늘 2026-05-02), When 목록을 그림, Then 그 행에 "5월 4일까지 답이 없으면 취소돼요"가 보인다', async () => {
    today('2026-05-02');
    enter(myApi({ items: [{ ...APPLIED, responseDeadline: '2026-05-04' }] }));

    expect(
      within(await row(JOB.title)).getByText('5월 4일까지 답이 없으면 취소돼요'),
    ).toBeVisible();
  });

  it('[APP-07] Given responseDeadline이 오늘인 APPLIED 지원, When 목록을 그림, Then "오늘까지 답이 없으면 취소돼요"가 보인다', async () => {
    today('2026-05-04');
    enter(myApi({ items: [{ ...APPLIED, responseDeadline: '2026-05-04' }] }));

    expect(within(await row(JOB.title)).getByText('오늘까지 답이 없으면 취소돼요')).toBeVisible();
  });

  it('[APP-07] Given ACCEPTED·REJECTED·CANCELED 지원과 대기 APPLIED 지원(responseDeadline null), When 목록을 그림, Then 응답 기한 문구가 없다', async () => {
    today('2026-05-02');
    const rejected = {
      ...ACCEPTED,
      id: 32,
      status: 'REJECTED',
      job: { ...JOB, id: 103, title: 'R' },
    } satisfies components['schemas']['ApplicationItem'];
    const canceled = {
      ...ACCEPTED,
      id: 33,
      status: 'CANCELED',
      canceledBy: 'APPLICANT',
      job: { ...JOB, id: 104, title: 'C' },
    } satisfies components['schemas']['ApplicationItem'];
    enter(myApi({ items: [APPLIED, ACCEPTED, rejected, canceled] }));

    await row(JOB.title);

    expect(screen.queryByText(/답이 없으면 취소돼요/)).not.toBeInTheDocument();
  });

  it('[APP-01] Given 날짜를 일부만 고른 지원과 전체를 고른 지원, When 렌더, Then 각 행에 고른 날짜가 M/d로 보인다', async () => {
    enter(myApi());

    expect(within(await row('사과 수확 일손 구합니다')).getByText('12/10')).toBeVisible();
    expect(within(await row('배 수확 일손')).getByText('12/10, 12/12, 12/14')).toBeVisible();
  });

  it('[APP-01] Given ApplicationItem 목록, When 렌더, Then 4.11 행 필드가 보인다', async () => {
    enter(myApi());
    const cells = within(await row(JOB.title));

    expect(cells.getByRole('link', { name: JOB.title })).toHaveAttribute('href', '/jobs/101');
    expect(cells.getByText('김농부')).toBeVisible();
    expect(cells.getByText('12/10')).toBeVisible();
    expect(cells.getByText('일당 120,000원')).toBeVisible();
    expect(cells.getByText('신청')).toBeVisible();
    expect(cells.queryByText('2099-12-02 10:15')).not.toBeInTheDocument();
  });

  it('[APP-01] Given status REJECTED, When 렌더, Then rejectReason이 보인다', async () => {
    enter(myApi({ items: [{ ...APPLIED, status: 'REJECTED', rejectReason: '인원이 찼습니다.' }] }));
    const cells = within(await row(JOB.title));

    expect(cells.getByText('거절')).toBeVisible();
    expect(cells.getByText('인원이 찼습니다.')).toBeVisible();
  });

  it.each([
    ['APPLICANT', '본인'],
    ['POSTER', '구인자'],
    ['SYSTEM', '자동'],
  ] as const)(
    '[APP-01] Given status CANCELED이고 canceledBy가 %s, When 렌더, Then "%s" 글자와 cancelReason이 보인다',
    async (canceledBy, label) => {
      enter(
        myApi({
          items: [
            { ...APPLIED, status: 'CANCELED', canceledBy, cancelReason: '일정이 바뀌었습니다.' },
          ],
        }),
      );
      const cells = within(await row(JOB.title));

      expect(cells.getByText(new RegExp(label))).toBeVisible();
      expect(cells.getByText(/일정이 바뀌었습니다\./)).toBeVisible();
    },
  );

  it('[APP-01] Given reviewable true, When 렌더, Then [평가] 링크다. myReviewWritten true면 "평가 완료"다', async () => {
    enter(
      myApi({
        items: [
          { ...ACCEPTED, status: 'COMPLETED', reviewable: true },
          { ...APPLIED, status: 'COMPLETED', myReviewWritten: true },
        ],
      }),
    );
    const reviewable = within(await row('배 수확 일손'));
    const written = within(await row(JOB.title));

    expect(reviewable.getByRole('link', { name: '평가' })).toHaveAttribute(
      'href',
      '/applications/31/review',
    );
    expect(written.getByText('평가 완료')).toBeVisible();
    expect(written.queryByRole('link', { name: '평가' })).not.toBeInTheDocument();
  });

  it('[APP-01] Given 0건, When 렌더, Then "지원한 공고가 없어요."와 /jobs 링크다', async () => {
    enter(myApi({ items: [] }));

    expect(await screen.findByText('지원한 공고가 없어요.')).toBeVisible();
    expect(screen.getByRole('link', { name: '공고 찾기' })).toHaveAttribute('href', '/jobs');
  });

  it('[APP-01] Given 상태 필터를 건 0건, When 렌더, Then "조건에 맞는 지원이 없어요."이고 링크가 없다', async () => {
    enter(myApi({ items: [] }), '/my/applications?status=ACCEPTED');

    expect(await screen.findByText('조건에 맞는 지원이 없어요.')).toBeVisible();
    expect(screen.queryByRole('link', { name: '공고 찾기' })).not.toBeInTheDocument();
  });

  it('[APP-01] Given URL status=ACCEPTED&page=2, When 렌더, Then GET /api/applications/mine에 status=ACCEPTED, page=1이다', async () => {
    const sent: Sent[] = [];
    enter(myApi({ sent }), '/my/applications?status=ACCEPTED&page=2');
    await row(JOB.title);

    const query = new URLSearchParams(sent[0]?.url.split('?')[1]);
    expect(query.get('status')).toBe('ACCEPTED');
    expect(query.get('page')).toBe('1');
  });
});

describe('내 지원 /my/applications 구인자 연락처', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-06] Given poster.phone이 있는 행, When 렌더, Then poster.name 옆에 그 번호가 tel: 링크로 보인다', async () => {
    enter(myApi());
    const cells = within(await row('배 수확 일손'));

    expect(cells.getByRole('link', { name: '010-0000-0008' })).toHaveAttribute(
      'href',
      'tel:010-0000-0008',
    );
  });

  it('[APP-06] Given status ACCEPTED이고 poster.phone이 null, When 렌더, Then "연락처 미등록"이다', async () => {
    enter(myApi({ items: [{ ...ACCEPTED, poster: { id: 8, name: '박과수', phone: null } }] }));
    const cells = within(await row('배 수확 일손'));

    expect(cells.getByText('연락처 미등록')).toBeVisible();
  });

  it('[APP-06] Given status APPLIED, REJECTED이고 phone이 null, When 렌더, Then 연락처 자리에 아무것도 보이지 않는다', async () => {
    enter(
      myApi({
        items: [
          APPLIED,
          { ...APPLIED, id: 32, status: 'REJECTED', job: { ...JOB, title: '배 공고' } },
        ],
      }),
    );
    const first = within(await row(JOB.title));
    const second = within(await row('배 공고'));

    expect(first.queryByText(/연락처/)).not.toBeInTheDocument();
    expect(second.queryByText(/연락처/)).not.toBeInTheDocument();
    expect(first.queryByRole('link', { name: /^tel|\d{3}-/ })).not.toBeInTheDocument();
  });
});

describe('내 지원 /my/applications 회원 전환', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given 내 지원, When 다른 탭에서 다른 회원으로 로그인해 me가 바뀜, Then 새 목록을 받기 전에도 앞 사람의 지원이 보이지 않는다', async () => {
    let memberId = 1;
    const base = myApi();
    const { client } = enter((request) => {
      if (request.url === '/api/members/me') {
        return Promise.resolve(json(200, { ...memberOf('USER'), id: memberId }));
      }
      if (memberId === 2 && hasQuery(request.url, '/api/applications/mine')) {
        return new Promise<Response>(() => undefined);
      }
      return base(request);
    });
    await row(JOB.title);

    memberId = 2;
    await act(() => client.invalidateQueries({ queryKey: meQueryKey }));

    await waitFor(() =>
      expect(screen.queryByRole('link', { name: JOB.title })).not.toBeInTheDocument(),
    );
  });
});

describe('내 지원 /my/applications 취소', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-01] Given [취소], When 단순 확인 모달에서 확인, Then POST /api/applications/{id}/cancel 뒤 토스트 "지원을 취소했어요"와 목록 새로고침이다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { fetchMock } = enter(myApi({ sent }));
    const cells = within(await row(JOB.title));

    await user.click(cells.getByRole('button', { name: '취소' }));
    const dialog = within(screen.getByRole('alertdialog'));
    expect(dialog.getByRole('heading', { name: '지원을 취소할까요?' })).toBeVisible();
    expect(sent.some((request) => request.method === 'POST')).toBe(false);
    await user.click(dialog.getByRole('button', { name: '지원 취소' }));

    expect(await screen.findByText('지원을 취소했어요')).toBeVisible();
    await waitFor(() =>
      expect(
        requestsOf(fetchMock).filter((request) =>
          request.startsWith('GET /api/applications/mine?'),
        ),
      ).toHaveLength(2),
    );
    expect(sent.find((request) => request.method === 'POST')?.url).toBe(
      '/api/applications/30/cancel',
    );
  });

  it('[APP-01] Given 마지막 페이지의 마지막 행, When 취소해 페이지가 비면(totalElements > 0), Then 목록을 감추고 페이지 이동만 보인다', async () => {
    const user = userEvent.setup();
    enter(
      myApi({
        items: [APPLIED],
        listAfterCancel: { content: [], page: 2, size: 20, totalElements: 20, totalPages: 1 },
      }),
      '/my/applications?page=2',
    );
    const cells = within(await row(JOB.title));

    await user.click(cells.getByRole('button', { name: '취소' }));
    await user.click(
      within(screen.getByRole('alertdialog')).getByRole('button', { name: '지원 취소' }),
    );

    expect(await screen.findByText('지원을 취소했어요')).toBeVisible();
    await waitFor(() =>
      expect(screen.queryByRole('list', { name: '내 지원' })).not.toBeInTheDocument(),
    );
    expect(screen.getByRole('navigation', { name: '페이지' })).toBeVisible();
  });

  it('[APP-01] Given status ACCEPTED 행의 [취소], When 클릭, Then 모달 안내에 "수락된 지원을 취소하면 노쇼 처리에 이의를 제기할 수 없어요."가 보인다', async () => {
    const user = userEvent.setup();
    enter(myApi());
    const cells = within(await row('배 수확 일손'));

    await user.click(cells.getByRole('button', { name: '취소' }));

    expect(
      within(screen.getByRole('alertdialog')).getByText(
        /수락된 지원을 취소하면 노쇼 처리에 이의를 제기할 수 없어요\./,
      ),
    ).toBeVisible();
  });

  function awaitingPosterApi(
    item: components['schemas']['ApplicationItem'],
    sent: Sent[],
    remaining = () => json(200, ACCEPTED),
  ) {
    const base = myApi({ items: [item], sent });
    return (request: ApiRequest) => {
      if (request.method === 'POST') {
        sent.push(request);
        return Promise.resolve(
          request.url.endsWith('/cancel-remaining')
            ? remaining()
            : json(409, { code: 'ATTENDANCE_AWAITING_POSTER', message: '', fieldErrors: [] }),
        );
      }
      return base(request);
    };
  }

  async function cancelAccepted(user: ReturnType<typeof userEvent.setup>) {
    const cells = within(await row(ACCEPTED.job.title));
    await user.click(cells.getByRole('button', { name: '취소' }));
    await user.click(
      within(screen.getByRole('alertdialog')).getByRole('button', { name: '지원 취소' }),
    );
  }

  it('[APP-01] Given 취소가 409 ATTENDANCE_AWAITING_POSTER이고 남은 날이 있음, When [남은 날 취소], Then POST cancel-remaining 뒤 토스트와 목록 새로고침이다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(awaitingPosterApi(ACCEPTED, sent));
    await cancelAccepted(user);

    const dialog = within(
      await screen.findByRole('alertdialog', { name: '남은 날만 취소할까요?' }),
    );
    expect(dialog.getByText(/구인자가 지난 근무를 아직 처리하지 않아/)).toBeVisible();
    expect(screen.queryByText(AWAITING_POSTER)).not.toBeInTheDocument();
    await user.click(dialog.getByRole('button', { name: '남은 날 취소' }));

    expect(await screen.findByText('남은 날을 취소했어요')).toBeVisible();
    expect(sent.filter(({ method }) => method === 'POST').map(({ url }) => url)).toEqual([
      '/api/applications/31/cancel',
      '/api/applications/31/cancel-remaining',
    ]);
    await waitFor(() =>
      expect(sent.filter(({ url }) => hasQuery(url, '/api/applications/mine'))).toHaveLength(2),
    );
    expect(queryAnyDialog()).not.toBeInTheDocument();
  });

  it('[APP-01] Given 남은 날 취소가 409 INVALID_STATE, When 확인, Then 남은 날이 없다는 토스트 뒤 목록을 다시 불러온다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(
      awaitingPosterApi(ACCEPTED, sent, () =>
        json(409, { code: 'INVALID_STATE', message: '', fieldErrors: [] }),
      ),
    );
    await cancelAccepted(user);
    await user.click(await screen.findByRole('button', { name: '남은 날 취소' }));

    expect(await screen.findByText(/취소할 남은 날이 없거나/)).toBeVisible();
    await waitFor(() =>
      expect(sent.filter(({ url }) => hasQuery(url, '/api/applications/mine'))).toHaveLength(2),
    );
    expect(queryAnyDialog()).not.toBeInTheDocument();
  });

  it('[APP-01] Given 남은 날 확인 창, When [닫기], Then cancel-remaining을 보내지 않는다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(awaitingPosterApi(ACCEPTED, sent));
    await cancelAccepted(user);

    const dialog = await screen.findByRole('alertdialog', { name: '남은 날만 취소할까요?' });
    await user.click(within(dialog).getByRole('button', { name: '닫기' }));

    expect(queryAnyDialog()).not.toBeInTheDocument();
    expect(sent.some(({ url }) => url.endsWith('/cancel-remaining'))).toBe(false);
  });

  it('[APP-01] Given 고른 날이 모두 지난 지원의 취소가 409 ATTENDANCE_AWAITING_POSTER, When 확인, Then 남은 날 확인 창 없이 3절 토스트다', async () => {
    const user = userEvent.setup();
    enter(awaitingPosterApi({ ...ACCEPTED, workDates: ['2020-12-10'] }, []));
    await cancelAccepted(user);

    expect(await screen.findByText(AWAITING_POSTER)).toBeVisible();
    expect(queryAnyDialog()).not.toBeInTheDocument();
  });

  it('[APP-01] Given 취소가 409 INVALID_STATE, When 확인, Then 3절 토스트 뒤 목록을 다시 불러온다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      myApi({
        cancel: () => json(409, { code: 'INVALID_STATE', message: '', fieldErrors: [] }),
      }),
    );
    const cells = within(await row(JOB.title));

    await user.click(cells.getByRole('button', { name: '취소' }));
    await user.click(
      within(screen.getByRole('alertdialog')).getByRole('button', { name: '지원 취소' }),
    );

    expect(await screen.findByText(INVALID_STATE)).toBeVisible();
    await waitFor(() =>
      expect(
        requestsOf(fetchMock).filter((request) =>
          request.startsWith('GET /api/applications/mine?'),
        ),
      ).toHaveLength(2),
    );
  });
});

describe('내 지원 /my/applications 근무일 펼치기', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-04] Given status ACCEPTED 행, When 펼치기, Then GET /api/applications/{id}/schedules를 부르고 근무일과 attendance 배지와 "자동 처리"가 보인다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(myApi());
    const cells = within(await row('배 수확 일손'));
    expect(requestsOf(fetchMock)).not.toContain('GET /api/applications/31/schedules');

    await user.click(cells.getByRole('button', { name: '근무일' }));

    const list = within(await screen.findByRole('list', { name: '근무일' }));
    expect(requestsOf(fetchMock)).toContain('GET /api/applications/31/schedules');
    expect(list.getAllByRole('listitem')).toHaveLength(3);
    const attended = within(itemOf(list.getByText('2099-12-10')));
    const autoNoShow = within(itemOf(list.getByText('2099-12-12')));
    const pending = within(itemOf(list.getByText('2099-12-14')));
    expect(attended.getByText('출근')).toBeVisible();
    expect(autoNoShow.getByText('노쇼')).toBeVisible();
    expect(autoNoShow.getByText('자동 처리')).toBeVisible();
    expect(pending.getByText('미처리')).toBeVisible();
  });

  it('[APP-04] Given 근무일을 펼친 ACCEPTED 행, When 지원을 취소, Then 근무일 목록도 함께 사라진다', async () => {
    const user = userEvent.setup();
    const base = myApi();
    let canceled = false;
    enter((request) => {
      if (request.method === 'POST' && request.url === '/api/applications/31/cancel') {
        canceled = true;
        return Promise.resolve(json(200, { ...ACCEPTED, status: 'CANCELED' }));
      }
      if (canceled && request.method === 'GET' && hasQuery(request.url, '/api/applications/mine')) {
        return Promise.resolve(
          json(
            200,
            page<components['schemas']['ApplicationItem']>([
              APPLIED,
              { ...ACCEPTED, status: 'CANCELED' },
            ]),
          ),
        );
      }
      return base(request);
    });
    const cells = within(await row('배 수확 일손'));

    await user.click(cells.getByRole('button', { name: '근무일' }));
    await screen.findByRole('list', { name: '근무일' });
    await user.click(cells.getByRole('button', { name: '취소' }));
    await user.click(
      within(screen.getByRole('alertdialog')).getByRole('button', { name: '지원 취소' }),
    );

    await waitFor(() =>
      expect(
        within(itemOf(screen.getByRole('link', { name: '배 수확 일손' }))).queryByRole('button', {
          name: '근무일',
        }),
      ).not.toBeInTheDocument(),
    );
    expect(screen.queryByRole('list', { name: '근무일' })).not.toBeInTheDocument();
  });

  it.each(['APPLIED', 'REJECTED', 'CANCELED'] as const)(
    '[APP-04] Given status %s 행, When 렌더, Then 펼치기가 없고 schedules를 부르지 않는다',
    async (status) => {
      const { fetchMock } = enter(myApi({ items: [{ ...APPLIED, status }] }));
      const cells = within(await row(JOB.title));

      expect(cells.queryByRole('button', { name: '근무일' })).not.toBeInTheDocument();
      expect(requestsOf(fetchMock).some((request) => request.includes('/schedules'))).toBe(false);
    },
  );
});

type WorkSchedule = components['schemas']['ScheduleItem'];

function work(id: number, workDate: string, overrides: Partial<WorkSchedule> = {}): WorkSchedule {
  return {
    id,
    applicationId: 31,
    workDate,
    attendance: 'PENDING',
    checkedBy: null,
    checkedAt: null,
    noShowFrom: `${workDate}T09:00:00+09:00`,
    checkinAvailable: false,
    codeInputAvailable: true,
    disputable: false,
    dispute: null,
    ...overrides,
  };
}

function workApi({
  schedules,
  fail,
  sent = [],
}: {
  schedules: readonly WorkSchedule[];
  fail?: Response;
  sent?: Sent[];
}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && hasQuery(url, '/api/applications/mine')) {
      return Promise.resolve(json(200, page([ACCEPTED])));
    }
    if (method === 'GET' && url === '/api/applications/mine/today') {
      return Promise.resolve(json(200, { application: null }));
    }
    if (method === 'GET' && url === '/api/applications/31/schedules') {
      sent.push(request);
      return Promise.resolve(json(200, schedules));
    }
    if (method === 'POST' && /^\/api\/schedules\/\d+\/(check-in|dispute)$/.test(url)) {
      sent.push(request);
      return Promise.resolve(fail ?? json(200, schedules[0]));
    }
    return undefined;
  };
}

async function expand(): Promise<BoundFunctions<typeof queries>> {
  const user = userEvent.setup();
  const cells = within(await row('배 수확 일손'));
  await user.click(cells.getByRole('button', { name: '근무일' }));
  return within(await screen.findByRole('list', { name: '근무일' }));
}

function posts(sent: readonly Sent[]): Sent[] {
  return sent.filter((request) => request.method === 'POST');
}

function schedulesRequests(sent: readonly Sent[]): number {
  return sent.filter((request) => request.method === 'GET').length;
}

describe('내 지원 /my/applications 출근 신고·노쇼 이의', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-04] (E-20) Given checkinAvailable true인 근무 행, When 펼치기, Then [출근 신고]가 보인다. false면 없다', async () => {
    enter(
      workApi({
        schedules: [work(701, '2099-12-10', { checkinAvailable: true }), work(702, '2099-12-12')],
      }),
    );
    const list = await expand();

    expect(
      within(itemOf(list.getByText('2099-12-10'))).getByRole('button', { name: '출근 신고' }),
    ).toBeVisible();
    expect(
      within(itemOf(list.getByText('2099-12-12'))).queryByRole('button', { name: '출근 신고' }),
    ).not.toBeInTheDocument();
  });

  it('[APP-04] (E-20) Given [출근 신고] 모달, When 코드를 비우고 확인, Then 본문에 code가 없는 POST check-in을 보내고 토스트와 근무 목록 무효화다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(workApi({ schedules: [work(701, '2099-12-10', { checkinAvailable: true })], sent }));
    const list = await expand();

    await user.click(list.getByRole('button', { name: '출근 신고' }));
    const dialog = within(screen.getByRole('dialog'));
    expect(dialog.getByRole('heading', { name: '출근을 신고할까요?' })).toBeVisible();
    expect(
      dialog.getByText(
        '구인자에게 받은 현장 확인 코드가 있으면 넣어 주세요. 코드 없이도 신고할 수 있어요.',
      ),
    ).toBeVisible();
    await user.click(dialog.getByRole('button', { name: '출근 신고' }));

    expect(await screen.findByText('출근을 신고했어요')).toBeVisible();
    expect(posts(sent)).toHaveLength(1);
    expect(posts(sent)[0]?.url).toBe('/api/schedules/701/check-in');
    expect(posts(sent)[0]?.body).toEqual({});
    await waitFor(() => expect(schedulesRequests(sent)).toBe(2));
    expect(queryAnyDialog()).not.toBeInTheDocument();
  });

  it('[APP-04] (E-20) Given [출근 신고] 모달, When 코드 482913을 넣고 확인, Then 본문 code: "482913"을 보낸다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(workApi({ schedules: [work(701, '2099-12-10', { checkinAvailable: true })], sent }));
    const list = await expand();

    await user.click(list.getByRole('button', { name: '출근 신고' }));
    const dialog = within(screen.getByRole('dialog'));
    await user.type(dialog.getByLabelText('현장 확인 코드'), '482913');
    await user.click(dialog.getByRole('button', { name: '출근 신고' }));

    await waitFor(() => expect(posts(sent)).toHaveLength(1));
    expect(posts(sent)[0]?.body).toEqual({ code: '482913' });
  });

  it('[APP-04] (E-20) Given 신고가 400 INVALID_INPUT(field code), When 확인, Then 입력 아래 서버 fieldErrors[].message가 보이고 모달이 닫히지 않는다', async () => {
    const user = userEvent.setup();
    enter(
      workApi({
        schedules: [work(701, '2099-12-10', { checkinAvailable: true })],
        fail: json(400, {
          code: 'INVALID_INPUT',
          message: '',
          fieldErrors: [{ field: 'code', message: '현장 확인 코드가 맞지 않습니다.' }],
        }),
      }),
    );
    const list = await expand();

    await user.click(list.getByRole('button', { name: '출근 신고' }));
    const dialog = within(screen.getByRole('dialog'));
    await user.type(dialog.getByLabelText('현장 확인 코드'), '111111');
    await user.click(dialog.getByRole('button', { name: '출근 신고' }));

    expect(await dialog.findByText('현장 확인 코드가 맞지 않습니다.')).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
  });

  it('[APP-04] (E-20) Given 신고가 500, When 코드 482913을 넣고 확인, Then 토스트만 보이고 모달과 입력한 코드가 그대로다', async () => {
    const user = userEvent.setup();
    enter(
      workApi({
        schedules: [work(701, '2099-12-10', { checkinAvailable: true })],
        fail: json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
      }),
    );
    const list = await expand();

    await user.click(list.getByRole('button', { name: '출근 신고' }));
    const dialog = within(screen.getByRole('dialog'));
    await user.type(dialog.getByLabelText('현장 확인 코드'), '482913');
    await user.click(dialog.getByRole('button', { name: '출근 신고' }));

    expect(await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
    expect(dialog.getByLabelText('현장 확인 코드')).toHaveValue('482913');
  });

  it('[APP-04] (E-20) Given 모든 요청이 네트워크 오류, When 코드를 넣고 확인, Then 목록이 [다시 시도]로 바뀌어도 모달과 입력한 코드가 그대로다', async () => {
    const user = userEvent.setup();
    let offline = false;
    const online = workApi({ schedules: [work(701, '2099-12-10', { checkinAvailable: true })] });
    enter((request) => {
      if (offline && request.url !== '/api/members/me') {
        return Promise.reject(new TypeError('Failed to fetch'));
      }
      return online(request);
    });
    const list = await expand();

    await user.click(list.getByRole('button', { name: '출근 신고' }));
    const dialog = within(screen.getByRole('dialog'));
    await user.type(dialog.getByLabelText('현장 확인 코드'), '482913');
    offline = true;
    await user.click(dialog.getByRole('button', { name: '출근 신고' }));

    expect(
      await screen.findByRole('button', { name: '다시 시도' }, { timeout: 4000 }),
    ).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
    expect(dialog.getByLabelText('현장 확인 코드')).toHaveValue('482913');
  });

  it('[APP-04] (E-20) Given codeInputAvailable false, When 모달 열기, Then 코드 입력이 없고 "코드 입력 횟수를 넘어 코드 없이 신고해요."가 보인다', async () => {
    const user = userEvent.setup();
    enter(
      workApi({
        schedules: [work(701, '2099-12-10', { checkinAvailable: true, codeInputAvailable: false })],
      }),
    );
    const list = await expand();

    await user.click(list.getByRole('button', { name: '출근 신고' }));

    const dialog = within(screen.getByRole('dialog'));
    expect(dialog.queryByLabelText('현장 확인 코드')).not.toBeInTheDocument();
    expect(dialog.getByText('코드 입력 횟수를 넘어 코드 없이 신고해요.')).toBeVisible();
  });

  it('[APP-04] (E-20) Given [출근 신고] 모달, When 숫자 5자리 코드를 넣고 확인, Then 요청하지 않고 code 문구가 보인다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(workApi({ schedules: [work(701, '2099-12-10', { checkinAvailable: true })], sent }));
    const list = await expand();

    await user.click(list.getByRole('button', { name: '출근 신고' }));
    const dialog = within(screen.getByRole('dialog'));
    await user.type(dialog.getByLabelText('현장 확인 코드'), '48291');
    await user.click(dialog.getByRole('button', { name: '출근 신고' }));

    expect(await dialog.findByText('현장 확인 코드는 숫자 6자리로 입력하세요.')).toBeVisible();
    expect(posts(sent)).toHaveLength(0);
  });

  it('[APP-04] Given checkinAt 08:47이고 checkinType CODE인 근무, When 펼치기, Then "출근 신고 08:47 (현장 확인)"이 보인다', async () => {
    enter(
      workApi({
        schedules: [
          work(701, '2099-12-10', {
            checkinAt: '2099-12-10T08:47:00+09:00',
            checkinType: 'CODE',
          }),
        ],
      }),
    );
    const list = await expand();

    expect(list.getByText('출근 신고 08:47 (현장 확인)')).toBeVisible();
  });

  it('[APP-04] (E-21) Given disputable true인 근무, When [이의 제기] 모달에서 사유를 적고 확인, Then POST dispute 본문 reason을 보내고 토스트다. 사유가 비면 요청하지 않는다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(workApi({ schedules: [work(701, '2099-12-10', { disputable: true })], sent }));
    const list = await expand();

    await user.click(list.getByRole('button', { name: '이의 제기' }));
    const dialog = within(screen.getByRole('dialog'));
    expect(dialog.getByRole('heading', { name: '노쇼 처리에 이의를 제기할까요?' })).toBeVisible();
    expect(
      dialog.getByText(
        '관리자가 출근 신고 기록과 이의 사유를 보고 판정해요. 이의가 기각되면 작업자 감점이 하나 더 붙어요.',
      ),
    ).toBeVisible();
    await user.click(dialog.getByRole('button', { name: '이의 제기' }));
    expect(await dialog.findByText('필수 항목입니다. 값을 입력하거나 고르세요.')).toBeVisible();
    expect(posts(sent)).toHaveLength(0);

    await user.type(dialog.getByLabelText('이의 사유'), '현장에서 출근했습니다.');
    await user.click(dialog.getByRole('button', { name: '이의 제기' }));

    expect(await screen.findByText('이의를 제기했어요')).toBeVisible();
    expect(posts(sent)[0]?.url).toBe('/api/schedules/701/dispute');
    expect(posts(sent)[0]?.body).toEqual({ reason: '현장에서 출근했습니다.' });
  });

  it('[APP-04] (E-21) Given attendance DISPUTED이고 dispute.status RECEIVED, When 펼치기, Then "이의 제기" 배지와 "접수" 배지가 보인다. DISMISSED이고 adminComment가 있으면 "기각" 배지와 사유가 보인다', async () => {
    const dispute = {
      id: 1,
      reason: '출근했습니다.',
      createdAt: '2099-12-11T10:00:00+09:00',
      processedAt: null,
    } satisfies Partial<components['schemas']['ScheduleDispute']>;
    enter(
      workApi({
        schedules: [
          work(701, '2099-12-10', {
            attendance: 'DISPUTED',
            dispute: { ...dispute, status: 'RECEIVED', adminComment: null },
          }),
          work(702, '2099-12-12', {
            attendance: 'NO_SHOW',
            dispute: { ...dispute, status: 'DISMISSED', adminComment: '출근 기록이 없습니다.' },
          }),
        ],
      }),
    );
    const list = await expand();

    const received = within(itemOf(list.getByText('2099-12-10')));
    expect(received.getByText('이의 제기')).toBeVisible();
    expect(received.getByText('접수')).toBeVisible();
    const dismissed = within(itemOf(list.getByText('2099-12-12')));
    expect(dismissed.getByText('기각')).toBeVisible();
    expect(dismissed.getByText('출근 기록이 없습니다.')).toBeVisible();
  });

  it('[APP-04] (E-21) Given dispute가 null인 근무, When 펼치기, Then 오류 없이 근무 행이 보이고 이의 배지가 없다', async () => {
    enter(workApi({ schedules: [work(701, '2099-12-10', { dispute: null })] }));
    const list = await expand();

    const item = within(itemOf(list.getByText('2099-12-10')));
    expect(item.getByText('미처리')).toBeVisible();
    expect(item.queryByText('접수')).not.toBeInTheDocument();
  });

  it('(ID 없음) Given 내 지원의 [취소] 확인 창, When 렌더, Then 설명 "취소한 지원은 되돌릴 수 없어요."가 보인다', async () => {
    const user = userEvent.setup();
    enter(myApi());

    await user.click(within(await row(JOB.title)).getByRole('button', { name: '취소' }));

    expect(
      screen.getByRole('alertdialog', { name: '지원을 취소할까요?' }),
    ).toHaveAccessibleDescription('취소한 지원은 되돌릴 수 없어요.');
  });

  it('[APP-04] Given status ACCEPTED 지원, When [취소], Then 모달에 수락 취소 안내가 보인다. APPLIED면 없다', async () => {
    const user = userEvent.setup();
    enter(myApi());
    await user.click(within(await row('배 수확 일손')).getByRole('button', { name: '취소' }));
    expect(
      within(screen.getByRole('alertdialog')).getByText(
        /수락된 지원을 취소하면 노쇼 처리에 이의를 제기할 수 없어요\./,
      ),
    ).toBeVisible();
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '닫기' }));

    await user.click(within(await row(JOB.title)).getByRole('button', { name: '취소' }));

    expect(
      within(screen.getByRole('alertdialog')).queryByText(/수락된 지원을 취소하면/),
    ).not.toBeInTheDocument();
  });

  it('[APP-04] Given 펼친 근무 영역, When 렌더, Then 근무 안내 문장이 보인다', async () => {
    enter(workApi({ schedules: [work(701, '2099-12-10')] }));
    await expand();

    expect(
      screen.getByText(
        '근무 당일에 출근을 신고하면 노쇼로 처리된 날부터 3일 뒤까지 이의를 제기할 수 있어요.',
      ),
    ).toBeVisible();
  });

  it.each([
    ['출근 신고', { checkinAvailable: true }],
    ['이의 제기', { disputable: true }],
  ])(
    '[APP-04] Given %s가 409 INVALID_STATE, When 확인, Then 3절 토스트 뒤 근무 목록을 다시 불러온다',
    async (name, flags) => {
      const user = userEvent.setup();
      const sent: Sent[] = [];
      enter(
        workApi({
          schedules: [work(701, '2099-12-10', flags)],
          fail: json(409, { code: 'INVALID_STATE', message: '', fieldErrors: [] }),
          sent,
        }),
      );
      const list = await expand();

      await user.click(list.getByRole('button', { name }));
      const dialog = within(screen.getByRole('dialog'));
      if (name === '이의 제기') {
        await user.type(dialog.getByLabelText('이의 사유'), '현장에서 출근했습니다.');
      }
      await user.click(dialog.getByRole('button', { name }));

      expect(await screen.findByText(INVALID_STATE)).toBeVisible();
      await waitFor(() => expect(schedulesRequests(sent)).toBe(2));
    },
  );

  it('[APP-04] Given 이의가 400 INVALID_INPUT(field reason), When 확인, Then 입력 아래 서버 fieldErrors[].message가 보이고 모달이 닫히지 않는다', async () => {
    const user = userEvent.setup();
    enter(
      workApi({
        schedules: [work(701, '2099-12-10', { disputable: true })],
        fail: json(400, {
          code: 'INVALID_INPUT',
          message: '',
          fieldErrors: [{ field: 'reason', message: '이미 이의가 접수된 근무입니다.' }],
        }),
      }),
    );
    const list = await expand();

    await user.click(list.getByRole('button', { name: '이의 제기' }));
    const dialog = within(screen.getByRole('dialog'));
    await user.type(dialog.getByLabelText('이의 사유'), '현장에서 출근했습니다.');
    await user.click(dialog.getByRole('button', { name: '이의 제기' }));

    expect(await dialog.findByText('이미 이의가 접수된 근무입니다.')).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
  });

  it('[APP-04] Given checkedBy SYSTEM인 근무와 ADMIN인 근무, When 펼치기, Then "자동 처리"와 "관리자 판정"이 보인다', async () => {
    enter(
      workApi({
        schedules: [
          work(701, '2099-12-10', { attendance: 'ATTENDED', checkedBy: 'SYSTEM' }),
          work(702, '2099-12-12', { attendance: 'ATTENDED', checkedBy: 'ADMIN' }),
        ],
      }),
    );
    const list = await expand();

    expect(within(itemOf(list.getByText('2099-12-10'))).getByText('자동 처리')).toBeVisible();
    expect(within(itemOf(list.getByText('2099-12-12'))).getByText('관리자 판정')).toBeVisible();
  });
});

describe('내 지원 /my/applications 좁은 화면', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  async function item(title: string): Promise<HTMLElement> {
    const link = await screen.findByRole('link', { name: title });
    const li = link.closest('li');
    if (li === null) {
      throw new Error(`${title} 항목이 없습니다.`);
    }
    return li;
  }

  it('[APP-01] Given 좁은 화면, When 내 지원을 그림, Then 표가 없고 "내 지원" 목록 항목에 값이 보이며 지원 시각은 없다', async () => {
    stubScreen(true);
    enter(myApi());
    await screen.findByRole('list', { name: '내 지원' });

    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    const applied = within(await item(JOB.title));
    expect(applied.getByRole('link', { name: JOB.title })).toHaveAttribute('href', '/jobs/101');
    expect(applied.getByText('신청')).toBeVisible();
    expect(applied.getByText('일당 120,000원')).toBeVisible();
    expect(applied.getByText('12/10')).toBeVisible();
    expect(applied.getByText('김농부')).toBeVisible();
    expect(screen.queryByText('2099-12-02 10:15')).not.toBeInTheDocument();

    const accepted = within(await item('배 수확 일손'));
    expect(accepted.getByText('수락')).toBeVisible();
    expect(accepted.getByRole('link', { name: '010-0000-0008' })).toHaveAttribute(
      'href',
      'tel:010-0000-0008',
    );
  });

  it('[APP-07] Given 좁은 화면, When 거절·취소 사유와 응답 기한이 있는 지원을 그림, Then 안내가 항목에 보인다', async () => {
    stubScreen(true);
    enter(
      myApi({
        items: [
          {
            ...APPLIED,
            id: 32,
            status: 'REJECTED',
            rejectReason: '인원이 찼습니다.',
            job: { ...JOB, title: '거절 공고' },
          },
          {
            ...APPLIED,
            id: 33,
            status: 'CANCELED',
            canceledBy: 'POSTER',
            cancelReason: '일정이 바뀌었습니다.',
            job: { ...JOB, title: '취소 공고' },
          },
          {
            ...APPLIED,
            id: 34,
            responseDeadline: '2099-12-20',
            job: { ...JOB, title: '기한 공고' },
          },
        ],
      }),
    );
    await screen.findByRole('list', { name: '내 지원' });

    expect(within(await item('거절 공고')).getByText('인원이 찼습니다.')).toBeVisible();
    const canceled = within(await item('취소 공고'));
    expect(canceled.getByText(/구인자 취소/)).toBeVisible();
    expect(canceled.getByText(/일정이 바뀌었습니다\./)).toBeVisible();
    expect(
      within(await item('기한 공고')).getByText('12월 20일까지 답이 없으면 취소돼요'),
    ).toBeVisible();
  });

  it('[APP-01] Given 좁은 화면, When APPLIED 항목의 [취소]를 확인, Then 지원을 취소하고 토스트와 새로고침이 끝난다', async () => {
    stubScreen(true);
    const sent: Sent[] = [];
    const { fetchMock } = enter(myApi({ sent }));
    const user = userEvent.setup();
    await screen.findByRole('list', { name: '내 지원' });

    await user.click(within(await item(JOB.title)).getByRole('button', { name: '취소' }));
    const dialog = within(screen.getByRole('alertdialog', { name: '지원을 취소할까요?' }));
    await user.click(dialog.getByRole('button', { name: '지원 취소' }));

    expect(await screen.findByText('지원을 취소했어요')).toBeVisible();
    expect(sent.find((request) => request.method === 'POST')?.url).toBe(
      '/api/applications/30/cancel',
    );
    await waitFor(() =>
      expect(
        requestsOf(fetchMock).filter((request) =>
          request.startsWith('GET /api/applications/mine?'),
        ),
      ).toHaveLength(2),
    );
  });

  it.each([true, false])(
    '[APP-01] Given 두 줄로 쓴 거절 사유, When 좁은 화면이 %s, Then 줄마다 나뉘어 보인다',
    async (narrow) => {
      stubScreen(narrow);
      enter(
        myApi({
          items: [{ ...APPLIED, status: 'REJECTED', rejectReason: '인원이 찼어요.\n다음에 봬요.' }],
        }),
      );

      expect(await screen.findByText('인원이 찼어요.')).toBeVisible();
      expect(screen.getByText('다음에 봬요.')).toBeVisible();
    },
  );

  it('[APP-01] Given 좁은 화면 거절된 지원, When 항목을 그림, Then 처리할 수 없어 버튼이 없다', async () => {
    stubScreen(true);
    enter(
      myApi({
        items: [{ ...APPLIED, status: 'REJECTED', rejectReason: '인원이 찼습니다.' }],
      }),
    );
    await screen.findByRole('list', { name: '내 지원' });

    expect(within(await item(JOB.title)).queryByRole('button')).not.toBeInTheDocument();
  });

  it('[APP-04] Given 좁은 화면 ACCEPTED 항목, When [근무일]을 펼치고 [출근 신고]를 확인, Then 근무일과 출근 신고 요청이 보인다', async () => {
    stubScreen(true);
    const sent: Sent[] = [];
    enter(
      workApi({
        schedules: [work(701, '2099-12-10', { checkinAvailable: true })],
        sent,
      }),
    );
    const user = userEvent.setup();
    await screen.findByRole('list', { name: '내 지원' });

    await user.click(within(await item('배 수확 일손')).getByRole('button', { name: '근무일' }));
    const schedules = within(await screen.findByRole('list', { name: '근무일' }));
    expect(schedules.getByText('2099-12-10')).toBeVisible();

    await user.click(schedules.getByRole('button', { name: '출근 신고' }));
    const dialog = within(screen.getByRole('dialog'));
    await user.click(dialog.getByRole('button', { name: '출근 신고' }));

    expect(await screen.findByText('출근을 신고했어요')).toBeVisible();
    expect(sent.filter((request) => request.method === 'POST').map((r) => r.url)).toEqual([
      '/api/schedules/701/check-in',
    ]);
  });

  it('[APP-04] Given 좁은 화면에서 근무일과 출근 신고 창을 엶, When 화면이 넓어지고 다시 좁아짐, Then 창과 펼친 근무일이 그대로다', async () => {
    const media = stubScreen(true);
    enter(workApi({ schedules: [work(701, '2099-12-10', { checkinAvailable: true })] }));
    const user = userEvent.setup();
    await screen.findByRole('list', { name: '내 지원' });
    await user.click(within(await item('배 수확 일손')).getByRole('button', { name: '근무일' }));
    await user.click(await screen.findByRole('button', { name: '출근 신고' }));
    expect(screen.getByRole('dialog')).toBeVisible();

    media.resize(false);
    expect(screen.getByRole('list', { name: '내 지원', hidden: true })).toBeInTheDocument();
    expect(screen.getByRole('dialog')).toBeVisible();
    expect(await screen.findByRole('list', { name: '근무일', hidden: true })).toBeInTheDocument();

    media.resize(true);
    expect(screen.getByRole('list', { name: '내 지원', hidden: true })).toBeInTheDocument();
    expect(screen.getByRole('dialog')).toBeVisible();
    expect(await screen.findByRole('list', { name: '근무일', hidden: true })).toBeInTheDocument();
  });

  it('[APP-01] Given 넓은 화면, When 내 지원을 그림, Then 좁은 화면과 같은 목록이고 표가 없다', async () => {
    stubScreen(false);
    enter(myApi());
    await row(JOB.title);

    expect(screen.getByRole('list', { name: '내 지원' })).toBeVisible();
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
  });
});

describe('내 지원 /my/applications 오늘 근무', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  const TODAY = {
    ...ACCEPTED,
    workAddress: '경북 청송군 주왕산면 12',
    todaySchedule: work(701, '2099-12-12', { checkinAvailable: true }),
  } satisfies components['schemas']['ApplicationItem'];

  function todayApi(
    respond: () => Response = () => json(200, { application: TODAY }),
    checkIn: () => Response = () => json(200, TODAY.todaySchedule),
    list: readonly components['schemas']['ApplicationItem'][] = [APPLIED],
  ): ApiHandler {
    const base = myApi({ items: list });
    return (request) => {
      if (request.url === '/api/applications/mine/today') {
        return Promise.resolve(respond());
      }
      if (request.method === 'POST' && request.url === '/api/schedules/701/check-in') {
        return Promise.resolve(checkIn());
      }
      return base(request);
    };
  }

  it('[APP-04] Given 오늘 근무가 있고 그 지원이 목록에 없음, When 내 지원을 상태로 거름, Then 맨 위에 시작 시간, 장소, [출근 신고], 전화 링크가 보인다', async () => {
    enter(todayApi(), '/my/applications?status=APPLIED');
    const card = await screen.findByRole('region', { name: '오늘 일하는 날' });
    const today = within(card);
    const list = await screen.findByRole('list', { name: '내 지원' });

    expect(today.getByRole('link', { name: '배 수확 일손' })).toHaveAttribute('href', '/jobs/102');
    expect(today.getByText('12월 12일 토요일')).toBeInTheDocument();
    expect(today.getByText(/08:00/)).toBeVisible();
    expect(today.getByText('경북 청송군 주왕산면 12')).toBeVisible();
    expect(today.getByRole('button', { name: '출근 신고' })).toBeVisible();
    expect(today.getByRole('link', { name: '박과수 님께 전화' })).toHaveAttribute(
      'href',
      'tel:010-0000-0008',
    );
    expect(card.compareDocumentPosition(list) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('[APP-04] Given 오늘 근무 카드, When 출근을 신고하고 응답이 옴, Then 카드에 신고한 시각이 보이고 버튼이 사라진다', async () => {
    const user = userEvent.setup();
    let checkedIn = false;
    enter(
      todayApi(
        () =>
          json(200, {
            application: checkedIn
              ? {
                  ...TODAY,
                  todaySchedule: work(701, '2099-12-12', {
                    checkinAt: '2099-12-12T07:52:00+09:00',
                    checkinType: 'SELF',
                  }),
                }
              : TODAY,
          }),
        () => {
          checkedIn = true;
          return json(200, TODAY.todaySchedule);
        },
      ),
    );
    const today = within(await screen.findByRole('region', { name: '오늘 일하는 날' }));

    await user.click(today.getByRole('button', { name: '출근 신고' }));
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: '출근 신고' }));

    expect(await today.findByText('07:52에 신고했어요')).toBeVisible();
    expect(today.queryByRole('button', { name: '출근 신고' })).not.toBeInTheDocument();
  });

  it('[APP-04] Given 오늘 근무가 없음, When 내 지원을 그림, Then 카드가 없다', async () => {
    const { fetchMock } = enter(myApi());
    await row(JOB.title);

    await waitFor(() =>
      expect(requestsOf(fetchMock)).toContain('GET /api/applications/mine/today'),
    );
    expect(screen.queryByRole('region', { name: '오늘 일하는 날' })).not.toBeInTheDocument();
  });

  it('[APP-04] Given 구인자 번호와 주소가 없는 오늘 근무, When 렌더, Then 연락처 미등록이고 전화 링크와 주소가 없다', async () => {
    enter(
      todayApi(() =>
        json(200, {
          application: { ...TODAY, workAddress: null, poster: { ...TODAY.poster, phone: null } },
        }),
      ),
    );
    const today = within(await screen.findByRole('region', { name: '오늘 일하는 날' }));

    expect(today.getByText('구인자 연락처 미등록')).toBeVisible();
    expect(today.queryByRole('link', { name: /전화/ })).not.toBeInTheDocument();
    expect(today.getAllByRole('listitem')).toHaveLength(1);
  });

  it('[APP-04] Given 오늘 근무 조회가 500, When [다시 시도], Then 목록은 그대로이고 카드가 보인다', async () => {
    const user = userEvent.setup();
    let failing = true;
    enter(
      todayApi(() =>
        failing
          ? json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] })
          : json(200, { application: TODAY }),
      ),
    );
    await row(JOB.title);
    expect(
      await screen.findByText(
        '오늘 근무를 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요.',
        undefined,
        {
          timeout: 4000,
        },
      ),
    ).toBeVisible();

    failing = false;
    await user.click(screen.getByRole('button', { name: '다시 시도' }));

    expect(await screen.findByRole('region', { name: '오늘 일하는 날' })).toBeVisible();
  });
});

describe('내 지원 /my/applications 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-01] Given 받은 지원 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(myApi());
    await row(JOB.title);

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(await row(JOB.title)).toBeVisible();
  });
});
