import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  currentLocation,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../../testing/session';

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
};

const PAID = {
  ...UNPAID,
  id: 701,
  jobTitle: '배 수확 일손',
  status: 'PAID',
  paidAt: '2099-12-16T11:45:00+09:00',
};

const INVALID_STATE = '현재 상태에서는 처리할 수 없습니다. 화면을 새로 불러왔습니다.';
const NOTICE = '지급 완료로 표시합니다. 실제 송금은 하지 않습니다.';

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

function settlementApi({
  items = [UNPAID, PAID],
  paid = () => json(200, { ...UNPAID, status: 'PAID' }),
  sent = [],
}: {
  items?: readonly unknown[];
  paid?: () => Response;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url.startsWith('/api/settlements?')) {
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
  const cell = await screen.findByRole('cell', { name: title });
  const tableRow = cell.closest('tr');
  if (tableRow === null) {
    throw new Error(`${title} 행이 없습니다.`);
  }
  return tableRow;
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

    expect(screen.getByRole('button', { name: '작업자' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: '구인자' })).toHaveAttribute('aria-pressed', 'false');
    expect(queryOf(sent).get('as')).toBe('WORKER');
    expect(queryOf(sent).get('page')).toBe('0');
  });

  it('[PAY-02] Given [구인자] 탭 클릭, When 렌더, Then URL이 as=POSTER, page 1이 되고 같은 값으로 조회한다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(settlementApi({ sent }), '/my/settlements?page=3');
    await row(UNPAID.jobTitle);

    await user.click(screen.getByRole('button', { name: '구인자' }));

    await waitFor(() => expect(sent).toHaveLength(2));
    expect(currentLocation()).toBe('/my/settlements?as=POSTER');
    expect(queryOf(sent, 1).get('as')).toBe('POSTER');
    expect(queryOf(sent, 1).get('page')).toBe('0');
    expect(screen.getByRole('button', { name: '구인자' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('[PAY-02] Given URL as=OTHER, When 렌더, Then as=WORKER로 조회한다', async () => {
    const sent: Sent[] = [];
    enter(settlementApi({ sent }), '/my/settlements?as=OTHER');
    await row(UNPAID.jobTitle);

    expect(queryOf(sent).get('as')).toBe('WORKER');
    expect(screen.getByRole('button', { name: '작업자' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('[PAY-02] Given as=WORKER SettlementItem, When 렌더, Then 행에 jobTitle, poster.name, dailyWage, workDays, amount, status 배지, paidAt, createdAt이 보인다', async () => {
    enter(settlementApi());
    const unpaid = within(await row(UNPAID.jobTitle));
    const paid = within(await row(PAID.jobTitle));

    expect(unpaid.getByText('김농부')).toBeVisible();
    expect(unpaid.queryByText('이일꾼')).not.toBeInTheDocument();
    expect(unpaid.getByText('120,000원')).toBeVisible();
    expect(unpaid.getByText('3일')).toBeVisible();
    expect(unpaid.getByText('360,000원')).toBeVisible();
    expect(unpaid.getByText('미지급')).toBeVisible();
    expect(unpaid.getByText('2099-12-15 09:30')).toBeVisible();
    expect(paid.getByText('지급 완료')).toBeVisible();
    expect(paid.getByText('2099-12-16 11:45')).toBeVisible();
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

    await user.selectOptions(screen.getByLabelText('상태'), 'UNPAID');

    await waitFor(() => expect(sent).toHaveLength(2));
    expect(currentLocation()).toBe('/my/settlements?as=POSTER&status=UNPAID');
    expect(queryOf(sent, 1).get('page')).toBe('0');
  });

  it('[PAY-02] Given 0건, When 렌더, Then "정산 내역이 없습니다."다', async () => {
    enter(settlementApi({ items: [] }));

    expect(await screen.findByText('정산 내역이 없습니다.')).toBeVisible();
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

    expect(screen.queryByRole('button', { name: '지급 완료' })).not.toBeInTheDocument();
  });

  it('[PAY-02] Given [지급 완료], When 클릭, Then 확인 모달이 뜨고 확인해야 POST /api/settlements/{id}/paid를 보낸다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(settlementApi({ sent }), '/my/settlements?as=POSTER');
    const cells = within(await row(UNPAID.jobTitle));

    await user.click(cells.getByRole('button', { name: '지급 완료' }));
    const dialog = within(screen.getByRole('dialog'));
    expect(dialog.getByText(NOTICE)).toBeVisible();
    expect(sent.some((request) => request.method === 'POST')).toBe(false);

    await user.click(dialog.getByRole('button', { name: '확인' }));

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
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: '닫기' }));

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(sent.some((request) => request.method === 'POST')).toBe(false);
  });

  it('[PAY-02] Given 지급 완료 성공, When 확인, Then 토스트 뒤 목록을 다시 불러온다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(settlementApi(), '/my/settlements?as=POSTER');
    const cells = within(await row(UNPAID.jobTitle));

    await user.click(cells.getByRole('button', { name: '지급 완료' }));
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: '확인' }));

    expect(await screen.findByText('지급 완료로 표시했습니다.')).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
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
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: '확인' }));

    expect(await screen.findByText(INVALID_STATE)).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
  });
});
