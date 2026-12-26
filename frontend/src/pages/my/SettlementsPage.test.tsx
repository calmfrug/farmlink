import { cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { HITSTOP_MS, IMPACT_MS, IMPACT_SCALE } from '../../lib/impact';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  controlClock,
  pulsedElement,
  pulses,
  restoreMotion,
  sets,
  stubMotion,
} from '../../testing/impact';
import { stubScreen } from '../../testing/media';
import {
  hasQuery,
  currentLocation,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
  queryAnyDialog,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';

vi.mock('@astryxdesign/core/hooks', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@astryxdesign/core/hooks')>();
  const { useImpactAnimator } = await import('../../testing/impact');
  return { ...actual, useAnimator: useImpactAnimator };
});

const UNPAID = {
  id: 700,
  applicationId: 30,
  jobTitle: '사과 수확 일손 구합니다',
  poster: { id: 7, name: '김농부' },
  worker: { id: 9, name: '이일꾼' },
  dailyWage: 120000,
  workDays: 3,
  amount: 360000,
  status: 'UNPAID',
  paidAt: null,
  createdAt: '2099-12-15T09:30:00+09:00',
} satisfies components['schemas']['SettlementItem'];

const PAID = {
  ...UNPAID,
  id: 701,
  jobTitle: '배 수확 일손',
  status: 'PAID',
  paidAt: '2099-12-16T11:45:00+09:00',
} satisfies components['schemas']['SettlementItem'];

const INVALID_STATE = '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.';
const NOTICE = '지급 완료로 표시해요. 실제 송금은 하지 않아요.';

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

function settlementApi({
  items = [UNPAID, PAID],
  paid = () => json(200, { ...UNPAID, status: 'PAID' }),
  sent = [],
}: {
  items?: readonly components['schemas']['SettlementItem'][];
  paid?: () => Response;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && hasQuery(url, '/api/settlements')) {
      sent.push(request);
      return Promise.resolve(json(200, page(items)));
    }
    if (method === 'POST' && url === '/api/settlements/700/paid') {
      sent.push(request);
      return Promise.resolve(paid());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/my/settlements') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

function queryOf(sent: readonly Sent[], index = 0): URLSearchParams {
  return new URLSearchParams(sent[index]?.url.split('?')[1]);
}

async function row(title: string): Promise<HTMLElement> {
  const heading = await screen.findByRole('heading', { name: title });
  const item = heading.closest('li');
  if (item === null) {
    throw new Error(`${title} 행이 없습니다.`);
  }
  return item;
}

function listRequests(fetchMock: ReturnType<typeof enter>['fetchMock']): string[] {
  return requestsOf(fetchMock).filter((request) => request.startsWith('GET /api/settlements?'));
}

describe('정산 /my/settlements 조회', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[PAY-02] Given URL에 as 없음, When 렌더, Then [작업자] 탭이 선택되고 GET /api/settlements에 as=WORKER를 보낸다', async () => {
    const sent: Sent[] = [];
    enter(settlementApi({ sent }));
    await row(UNPAID.jobTitle);

    expect(screen.getByRole('radio', { name: '작업자' })).toBeChecked();
    expect(screen.getByRole('radio', { name: '구인자' })).not.toBeChecked();
    expect(queryOf(sent).get('as')).toBe('WORKER');
    expect(queryOf(sent).get('page')).toBe('0');
  });

  it('[PAY-02] Given [구인자] 탭 클릭, When 렌더, Then URL이 as=POSTER, page 1이 되고 같은 값으로 조회한다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(settlementApi({ sent }), '/my/settlements?page=3');
    await row(UNPAID.jobTitle);

    await user.click(screen.getByRole('radio', { name: '구인자' }));

    await waitFor(() => expect(sent).toHaveLength(2));
    expect(currentLocation()).toBe('/my/settlements?as=POSTER');
    expect(queryOf(sent, 1).get('as')).toBe('POSTER');
    expect(queryOf(sent, 1).get('page')).toBe('0');
    expect(screen.getByRole('radio', { name: '구인자' })).toBeChecked();
  });

  it('(ID 없음) Given 작업자 목록, When 구인자 탭의 응답을 기다림, Then 작업자 행이 남지 않고 [지급 완료]도 없다', async () => {
    const user = userEvent.setup();
    const inner = settlementApi();
    enter((request) => {
      if (request.method === 'GET' && request.url.includes('as=POSTER')) {
        return new Promise<Response>(() => undefined);
      }
      return inner(request);
    });
    await row(UNPAID.jobTitle);

    await user.click(screen.getByRole('radio', { name: '구인자' }));

    await waitFor(() => expect(screen.queryByText(UNPAID.jobTitle)).not.toBeInTheDocument());
    expect(screen.queryByRole('list', { name: '정산' })).not.toBeInTheDocument();
  });

  it('[PAY-02] Given URL as=OTHER, When 렌더, Then as=WORKER로 조회한다', async () => {
    const sent: Sent[] = [];
    enter(settlementApi({ sent }), '/my/settlements?as=OTHER');
    await row(UNPAID.jobTitle);

    expect(queryOf(sent).get('as')).toBe('WORKER');
    expect(screen.getByRole('radio', { name: '작업자' })).toBeChecked();
  });

  it('[PAY-02] Given as=WORKER SettlementItem, When 렌더, Then 행에 jobTitle, poster.name, dailyWage, workDays, amount, status 배지, paidAt, createdAt이 보인다', async () => {
    enter(settlementApi());
    const unpaid = within(await row(UNPAID.jobTitle));
    const paid = within(await row(PAID.jobTitle));

    expect(unpaid.getByText('김농부')).toBeVisible();
    expect(unpaid.queryByText('이일꾼')).not.toBeInTheDocument();
    expect(unpaid.getByText('일당 120,000원, 3일')).toBeVisible();
    expect(unpaid.getByText('360,000원')).toBeVisible();
    expect(unpaid.getByText('미지급')).toBeVisible();
    expect(unpaid.getByText('2099-12-15 생성')).toBeVisible();
    expect(paid.getByText('지급 완료')).toBeVisible();
    expect(paid.getByText('2099-12-16 지급')).toBeVisible();
  });

  it('[PAY-01] Given 시급 정산과 일당 정산, When 렌더, Then "시급 11,500원, 10시간"과 "일당 135,000원, 1일"이 보인다', async () => {
    enter(
      settlementApi({
        items: [
          { ...UNPAID, dailyWage: 57500, hourlyWage: 11500, workMinutes: 300, workDays: 2 },
          { ...PAID, dailyWage: 135000, workDays: 1 },
        ],
      }),
    );

    expect(within(await row(UNPAID.jobTitle)).getByText('시급 11,500원, 10시간')).toBeVisible();
    expect(within(await row(PAID.jobTitle)).getByText('일당 135,000원, 1일')).toBeVisible();
  });

  it('[PAY-02] Given as=POSTER, When 렌더, Then 상대방 칸이 worker.name이다', async () => {
    enter(settlementApi(), '/my/settlements?as=POSTER');
    const cells = within(await row(UNPAID.jobTitle));

    expect(cells.getByText('이일꾼')).toBeVisible();
    expect(cells.queryByText('김농부')).not.toBeInTheDocument();
  });

  it('[PAY-02] Given URL status=PAID, When 렌더, Then status=PAID로 조회한다', async () => {
    const sent: Sent[] = [];
    enter(settlementApi({ sent }), '/my/settlements?status=PAID');
    await row(UNPAID.jobTitle);

    expect(queryOf(sent).get('status')).toBe('PAID');
  });

  it('[PAY-02] Given URL status=OTHER&page=2, When 렌더, Then status를 보내지 않고 page=1이다', async () => {
    const sent: Sent[] = [];
    enter(settlementApi({ sent }), '/my/settlements?status=OTHER&page=2');
    await row(UNPAID.jobTitle);

    expect(queryOf(sent).has('status')).toBe(false);
    expect(queryOf(sent).get('page')).toBe('1');
  });

  it('[PAY-02] Given 상태 필터를 바꿈, When 선택, Then URL에 status가 들어가고 page가 1로 돌아간다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(settlementApi({ sent }), '/my/settlements?as=POSTER&page=2');
    await row(UNPAID.jobTitle);

    await user.click(
      within(screen.getByRole('group', { name: '상태' })).getByRole('button', { name: '미지급' }),
    );

    await waitFor(() => expect(sent).toHaveLength(2));
    expect(currentLocation()).toBe('/my/settlements?as=POSTER&status=UNPAID');
    expect(queryOf(sent, 1).get('page')).toBe('0');
  });

  it('[PAY-02] Given 0건, When 렌더, Then "정산 내역이 없어요."다', async () => {
    enter(settlementApi({ items: [] }));

    expect(await screen.findByText('정산 내역이 없어요.')).toBeVisible();
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
  });
});

describe('정산 /my/settlements 지급 완료', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[PAY-02] Given as=POSTER, When 렌더, Then UNPAID 행에만 [지급 완료]가 있다', async () => {
    enter(settlementApi(), '/my/settlements?as=POSTER');
    const unpaid = within(await row(UNPAID.jobTitle));
    const paid = within(await row(PAID.jobTitle));

    expect(unpaid.getByRole('button', { name: '지급 완료' })).toBeVisible();
    expect(paid.queryByRole('button', { name: '지급 완료' })).not.toBeInTheDocument();
  });

  it('[PAY-02] Given as=WORKER, When 렌더, Then [지급 완료]가 없다', async () => {
    enter(settlementApi());
    await row(UNPAID.jobTitle);

    expect(
      within(screen.getByRole('list', { name: '정산' })).queryByRole('button'),
    ).not.toBeInTheDocument();
  });

  it('[PAY-02] Given [지급 완료], When 클릭, Then 확인 모달이 뜨고 확인해야 POST /api/settlements/{id}/paid를 보낸다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(settlementApi({ sent }), '/my/settlements?as=POSTER');
    const cells = within(await row(UNPAID.jobTitle));

    await user.click(cells.getByRole('button', { name: '지급 완료' }));
    const dialog = within(screen.getByRole('alertdialog'));
    expect(dialog.getByText(NOTICE)).toBeVisible();
    expect(sent.some((request) => request.method === 'POST')).toBe(false);

    await user.click(dialog.getByRole('button', { name: '표시' }));

    await waitFor(() => expect(sent.some((request) => request.method === 'POST')).toBe(true));
    expect(sent.find((request) => request.method === 'POST')?.url).toBe(
      '/api/settlements/700/paid',
    );
  });

  it('[PAY-02] Given 모달의 [닫기], When 클릭, Then 요청 없이 모달이 닫힌다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(settlementApi({ sent }), '/my/settlements?as=POSTER');
    const cells = within(await row(UNPAID.jobTitle));

    await user.click(cells.getByRole('button', { name: '지급 완료' }));
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '닫기' }));

    expect(queryAnyDialog()).not.toBeInTheDocument();
    expect(sent.some((request) => request.method === 'POST')).toBe(false);
  });

  it('[PAY-02] Given 지급 완료 성공, When 확인, Then 토스트 뒤 목록을 다시 불러온다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(settlementApi(), '/my/settlements?as=POSTER');
    const cells = within(await row(UNPAID.jobTitle));

    await user.click(cells.getByRole('button', { name: '지급 완료' }));
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '표시' }));

    expect(await screen.findByText('지급 완료로 표시했어요')).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    await waitFor(() => expect(queryAnyDialog()).not.toBeInTheDocument());
  });

  it('[PAY-02] Given 지급 완료가 409 INVALID_STATE, When 확인, Then 3절 토스트 뒤 목록을 다시 불러온다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      settlementApi({
        paid: () => json(409, { code: 'INVALID_STATE', message: '', fieldErrors: [] }),
      }),
      '/my/settlements?as=POSTER',
    );
    const cells = within(await row(UNPAID.jobTitle));

    await user.click(cells.getByRole('button', { name: '지급 완료' }));
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '표시' }));

    expect(await screen.findByText(INVALID_STATE)).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
  });
});

describe('정산 /my/settlements 지급 완료 강조', () => {
  afterEach(() => {
    restoreMotion();
  });

  function payingApi(paid: () => Response = () => json(200, { ...UNPAID, status: 'PAID' })) {
    let done = false;
    const handle: ApiHandler = (request) => {
      if (request.method === 'GET' && hasQuery(request.url, '/api/settlements')) {
        return Promise.resolve(
          json(
            200,
            page<components['schemas']['SettlementItem']>([
              done ? { ...UNPAID, status: 'PAID' } : UNPAID,
              PAID,
            ]),
          ),
        );
      }
      if (request.method === 'POST' && request.url === '/api/settlements/700/paid') {
        const response = paid();
        done = response.ok;
        return Promise.resolve(response);
      }
      return undefined;
    };
    return handle;
  }

  async function confirmPaid(): Promise<void> {
    const user = userEvent.setup();
    const cells = within(await row(UNPAID.jobTitle));
    await user.click(cells.getByRole('button', { name: '지급 완료' }));
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '표시' }));
  }

  it('[PAY-02] Given 지급 완료 성공, When 응답 직후, Then HITSTOP_MS 동안 토스트와 새로고침 없이 그대로이고 지난 뒤 한 번씩 일어난다', async () => {
    stubMotion();
    const clock = controlClock();
    const { client, fetchMock } = enter(payingApi(), '/my/settlements?as=POSTER');
    const invalidate = vi.spyOn(client, 'invalidateQueries');

    await confirmPaid();

    await waitFor(() => expect(clock.pending('hold')).toBe(1));
    expect(clock.delays('hold')).toEqual([HITSTOP_MS]);
    expect(screen.queryByText('지급 완료로 표시했어요')).not.toBeInTheDocument();
    expect(listRequests(fetchMock)).toHaveLength(1);
    expect(invalidate).not.toHaveBeenCalled();
    expect(within(await row(UNPAID.jobTitle)).getByText('미지급')).toBeVisible();

    clock.fire('hold');

    expect(await screen.findByText('지급 완료로 표시했어요')).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    expect(screen.getAllByText('지급 완료로 표시했어요')).toHaveLength(1);
    expect(invalidate).toHaveBeenCalledTimes(1);
  });

  it('[PAY-02] Given 같은 상태의 다른 행이 있음, When 지급 완료 성공, Then 누른 행의 배지만 IMPACT_SCALE로 한 번 커졌다 돌아온다', async () => {
    stubMotion();
    const clock = controlClock();
    enter(payingApi(), '/my/settlements?as=POSTER');
    await confirmPaid();
    await waitFor(() => expect(clock.pending('hold')).toBe(1));
    expect(pulses).toEqual([]);

    clock.fire('hold');

    await waitFor(() => expect(pulses).toHaveLength(1));
    const target = pulsedElement();
    const acted = await row(UNPAID.jobTitle);
    const other = await row(PAID.jobTitle);
    expect(pulses[0]?.scale).toBe(IMPACT_SCALE);
    expect(target).toBeInstanceOf(HTMLElement);
    expect(acted).toContainElement(target);
    expect(other).not.toContainElement(target);
    expect(within(target).getByText('지급 완료')).toBeVisible();

    expect(clock.pending('back')).toBe(1);
    expect(clock.delays('back')).toEqual([IMPACT_MS / 2]);
    expect(clock.delays('end')).toEqual([IMPACT_MS]);
    expect(clock.pending('end')).toBe(1);
    clock.fire('back');
    expect(pulses.map((pulse) => pulse.scale)).toEqual([IMPACT_SCALE, 1]);
    expect(sets).toEqual([]);
    clock.fire('end');
    expect(clock.pending('end')).toBe(0);
    expect(clock.pending('back')).toBe(0);
    expect(sets.map((set) => set.scale)).toEqual([1, 1]);
    expect(pulses.map((pulse) => pulse.element)).toEqual([target, target]);
  });

  it('[PAY-02] Given prefers-reduced-motion: reduce, When 지급 완료 성공, Then 멈춤과 강조 없이 바로 그린다', async () => {
    stubMotion({ reduced: true });
    const clock = controlClock();
    const { fetchMock } = enter(payingApi(), '/my/settlements?as=POSTER');

    await confirmPaid();

    expect(await screen.findByText('지급 완료로 표시했어요')).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    expect(clock.pending('hold')).toBe(0);
    expect(clock.pending('back')).toBe(0);
    expect(clock.pending('end')).toBe(0);
    expect(pulses).toEqual([]);
  });

  it('[PAY-02] Given 멈춤 중, When 화면이 사라짐, Then 타이머가 남지 않고 토스트와 무효화는 한 번만 일어난다', async () => {
    stubMotion();
    const clock = controlClock();
    const { client } = enter(payingApi(), '/my/settlements?as=POSTER');
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await confirmPaid();
    await waitFor(() => expect(clock.pending('hold')).toBe(1));

    cleanup();

    expect(clock.pending('hold')).toBe(0);
    await waitFor(() => expect(invalidate).toHaveBeenCalledTimes(1));
    expect(clock.pending('back')).toBe(0);
    expect(clock.pending('end')).toBe(0);
    expect(pulses).toEqual([]);
  });

  it('[PAY-02] Given 지급 완료가 409 INVALID_STATE, When 확인, Then 멈춤 없이 바로 오류 토스트를 보이고 강조하지 않는다', async () => {
    stubMotion();
    const clock = controlClock();
    enter(
      payingApi(() => json(409, { code: 'INVALID_STATE', message: '', fieldErrors: [] })),
      '/my/settlements?as=POSTER',
    );

    await confirmPaid();

    expect(await screen.findByText(INVALID_STATE)).toBeVisible();
    expect(clock.pending('hold')).toBe(0);
    expect(pulses).toEqual([]);
  });

  it('[PAY-02] Given 상태 필터가 미지급, When 지급 완료로 행이 목록을 떠남, Then 나중에 [전체]로 바꿔도 그 행을 강조하지 않는다', async () => {
    const user = userEvent.setup();
    stubMotion();
    const clock = controlClock();
    let done = false;
    enter((request) => {
      if (request.method === 'GET' && hasQuery(request.url, '/api/settlements')) {
        const status = new URLSearchParams(request.url.split('?')[1]).get('status');
        const all: components['schemas']['SettlementItem'][] = [
          done ? { ...UNPAID, status: 'PAID' } : UNPAID,
          PAID,
        ];
        return Promise.resolve(
          json(200, page(all.filter((item) => status === null || item.status === status))),
        );
      }
      if (request.method === 'POST' && request.url === '/api/settlements/700/paid') {
        done = true;
        return Promise.resolve(json(200, { ...UNPAID, status: 'PAID' }));
      }
      return undefined;
    }, '/my/settlements?as=POSTER&status=UNPAID');
    await confirmPaid();
    await waitFor(() => expect(clock.pending('hold')).toBe(1));

    clock.fire('hold');

    await waitFor(() =>
      expect(screen.queryByRole('heading', { name: UNPAID.jobTitle })).toBeNull(),
    );
    expect(pulses).toEqual([]);

    await user.click(
      within(screen.getByRole('group', { name: '상태' })).getByRole('button', { name: '전체' }),
    );

    expect(within(await row(UNPAID.jobTitle)).getByText('지급 완료')).toBeVisible();
    expect(pulses).toEqual([]);
    expect(clock.pending('back')).toBe(0);
  });
});

describe('정산 /my/settlements 좁은 화면', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function item(title: string): Promise<HTMLElement> {
    const text = await screen.findByText(title);
    const li = text.closest('li');
    if (li === null) {
      throw new Error(`${title} 항목이 없습니다.`);
    }
    return li;
  }

  it('[PAY-02] Given 좁은 화면, When 정산을 그림, Then 표가 없고 "정산" 목록 항목에 4.12 값이 보이며 시각은 없다', async () => {
    stubScreen(true);
    enter(settlementApi(), '/my/settlements?as=POSTER');
    const list = await screen.findByRole('list', { name: '정산' });

    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    const unpaid = within(await item(UNPAID.jobTitle));
    expect(within(list).getByText(UNPAID.jobTitle)).toBeVisible();
    expect(unpaid.getByText('미지급')).toBeVisible();
    expect(unpaid.getByText('360,000원')).toBeVisible();
    expect(unpaid.getByText('일당 120,000원, 3일')).toBeVisible();
    expect(unpaid.getByText('이일꾼')).toBeVisible();
    expect(screen.queryByText(/09:30/)).not.toBeInTheDocument();
    expect(unpaid.getByText('2099-12-15 생성')).toBeVisible();

    const paid = within(await item(PAID.jobTitle));
    expect(paid.getByText('지급 완료')).toBeVisible();
    expect(paid.getByText('2099-12-16 지급')).toBeVisible();
    expect(screen.queryByText(/11:45/)).not.toBeInTheDocument();
  });

  it('[PAY-02] Given 좁은 화면 구인자 탭, When [지급 완료]를 확인, Then 목록 항목에서 POST와 토스트와 새로고침이 끝난다', async () => {
    stubScreen(true);
    const sent: Sent[] = [];
    const { fetchMock } = enter(settlementApi({ sent }), '/my/settlements?as=POSTER');
    const user = userEvent.setup();
    await screen.findByRole('list', { name: '정산' });

    await user.click(
      within(await item(UNPAID.jobTitle)).getByRole('button', { name: '지급 완료' }),
    );
    const dialog = within(screen.getByRole('alertdialog', { name: '지급 완료로 표시할까요?' }));
    expect(dialog.getByText(NOTICE)).toBeVisible();
    await user.click(dialog.getByRole('button', { name: '표시' }));

    expect(await screen.findByText('지급 완료로 표시했어요')).toBeVisible();
    expect(sent.filter((request) => request.method === 'POST').map((r) => r.url)).toEqual([
      '/api/settlements/700/paid',
    ]);
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
  });

  it('[PAY-02] Given 좁은 화면 작업자 탭, When 정산을 그림, Then 처리할 수 없는 항목에 버튼이 없다', async () => {
    stubScreen(true);
    enter(settlementApi(), '/my/settlements');
    await screen.findByRole('list', { name: '정산' });

    expect(within(await item(UNPAID.jobTitle)).queryByRole('button')).not.toBeInTheDocument();
  });

  it('[PAY-02] Given 넓은 화면, When 정산을 그림, Then 좁은 화면과 같은 목록이고 표가 없다', async () => {
    stubScreen(false);
    enter(settlementApi());
    await row(UNPAID.jobTitle);

    expect(screen.getByRole('list', { name: '정산' })).toBeVisible();
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
  });
});

describe('정산 /my/settlements 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[PAY-02] Given 받은 정산 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(settlementApi());
    await row(UNPAID.jobTitle);

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(await row(UNPAID.jobTitle)).toBeVisible();
  });
});
