import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  hasQuery,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
  queryAnyDialog,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';
import type { FieldError } from '../../api/apiError';

const DONE = {
  id: 41,
  targetDate: '2026-12-10',
  status: 'COMPLETED',
  startedAt: '2026-12-11T00:05:00+09:00',
  endedAt: '2026-12-11T00:06:30+09:00',
  steps: [
    {
      name: 'CLOSE_RECRUITING',
      status: 'COMPLETED',
      readCount: 3,
      writeCount: 3,
      skipCount: 0,
    },
    {
      name: 'AUTO_ATTENDANCE',
      status: 'COMPLETED',
      readCount: 12,
      writeCount: 10,
      skipCount: 0,
    },
    { name: 'STATS', status: 'COMPLETED', readCount: 17, writeCount: 17, skipCount: 0 },
  ],
} satisfies components['schemas']['BatchExecutionItem'];

const RUNNING = {
  id: 42,
  targetDate: '2026-12-11',
  status: 'STARTED',
  startedAt: '2026-12-12T00:05:00+09:00',
  endedAt: null,
  steps: [
    { name: 'CLOSE_RECRUITING', status: 'STARTED', readCount: 0, writeCount: 0, skipCount: 0 },
  ],
} satisfies components['schemas']['BatchExecutionItem'];

const FAILED = {
  id: 40,
  targetDate: '2026-12-09',
  status: 'FAILED',
  startedAt: '2026-12-10T00:05:00+09:00',
  endedAt: '2026-12-10T00:05:10+09:00',
  steps: [{ name: 'GRADE', status: 'FAILED', readCount: 5, writeCount: 0, skipCount: 0 }],
} satisfies components['schemas']['BatchExecutionItem'];

const TARGET_MESSAGE = '기준일은 오늘보다 앞 날짜로 고르세요.';
const INVALID_STATE_MESSAGE = '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.';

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

function batchApi({
  content = [RUNNING, DONE, FAILED],
  run = () => json(200, RUNNING),
  sent = [],
}: {
  content?: readonly components['schemas']['BatchExecutionItem'][];
  run?: () => Response;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && hasQuery(url, '/api/admin/batch/executions')) {
      return Promise.resolve(json(200, page(content)));
    }
    if (method === 'POST' && url === '/api/admin/batch/daily') {
      sent.push(request);
      return Promise.resolve(run());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler = batchApi(), path = '/admin/batch') {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle });
}

function listRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) =>
    line.startsWith('GET /api/admin/batch/executions?'),
  );
}

function failure(status: number, code: ErrorCode, fieldErrors: readonly FieldError[] = []) {
  return () => json(status, { code, message: '', fieldErrors });
}

async function submitTarget(user: ReturnType<typeof userEvent.setup>, targetDate: string) {
  fireEvent.change(await screen.findByLabelText('기준일'), { target: { value: targetDate } });
  await user.click(screen.getByRole('button', { name: '실행' }));
}

describe('관리자 배치', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[BAT-01] Given targetDate가 todayKst()와 같음, When [실행], Then 요청하지 않고 "기준일은 오늘보다 앞 날짜로 고르세요."다. 어제면 통과한다', async () => {
    const sent: Sent[] = [];
    enter(batchApi({ sent }));
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });

    await submitTarget(user, '2026-12-12');

    expect(await screen.findByText(TARGET_MESSAGE)).toBeVisible();
    expect(queryAnyDialog()).toBeNull();
    expect(sent).toEqual([]);

    await submitTarget(user, '2026-12-11');

    expect(await screen.findByRole('alertdialog')).toBeVisible();
    expect(screen.queryByText(TARGET_MESSAGE)).toBeNull();
    expect(sent).toEqual([]);
  });

  it('[BAT-01] Given 유효한 targetDate, When [실행]과 단순 확인, Then POST /api/admin/batch/daily 본문에 targetDate가 있고 성공 뒤 토스트와 [admin, batch], [admin, stats] 무효화다', async () => {
    const sent: Sent[] = [];
    const { client, fetchMock } = enter(batchApi({ sent }));
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await screen.findByText('41');

    await submitTarget(user, '2026-12-11');
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '실행' }),
    );

    expect(await screen.findByText('배치를 실행했어요')).toBeVisible();
    expect(sent).toHaveLength(1);
    expect(sent[0]?.body).toEqual({ targetDate: '2026-12-11' });
    const keys = invalidate.mock.calls.map(([filter]) => filter?.queryKey);
    expect(keys).toContainEqual(['admin', 'batch']);
    expect(keys).toContainEqual(['admin', 'stats']);
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    expect(queryAnyDialog()).toBeNull();
  });

  it('[BAT-01] Given 실행 중인 배치, When 10초마다 시간이 지남, Then 저절로 다시 조회해 완료로 바뀌고 그 뒤에는 조회하지 않는다', async () => {
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    let calls = 0;
    const { fetchMock } = enter(({ method, url }) => {
      if (method !== 'GET' || !hasQuery(url, '/api/admin/batch/executions')) {
        return undefined;
      }
      calls += 1;
      return Promise.resolve(
        json(200, page([calls === 1 ? RUNNING : { ...DONE, id: RUNNING.id }])),
      );
    });
    const row = within(await screen.findByRole('row', { name: /^42/ }));
    expect(row.getAllByText('실행 중')).toHaveLength(2);

    act(() => {
      vi.advanceTimersByTime(10_000);
    });

    await waitFor(() => expect(screen.queryByText('실행 중')).toBeNull());
    expect(screen.getAllByText('완료').length).toBeGreaterThan(0);
    act(() => {
      vi.advanceTimersByTime(60_000);
    });
    expect(listRequests(fetchMock)).toHaveLength(2);
  });

  it('[BAT-01] Given 실행이 409 INVALID_STATE, When 확인, Then INVALID_STATE 토스트다 (실행 중인 배치)', async () => {
    enter(batchApi({ run: failure(409, 'INVALID_STATE') }));
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });

    await submitTarget(user, '2026-12-11');
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '실행' }),
    );

    expect(await screen.findByText(INVALID_STATE_MESSAGE)).toBeVisible();
  });

  it('[BAT-01] Given 실행이 400 INVALID_INPUT이고 fieldErrors에 targetDate, When 확인, Then targetDate 아래 서버 문구다', async () => {
    enter(
      batchApi({
        run: failure(400, 'INVALID_INPUT', [
          { field: 'targetDate', message: '기준일은 오늘보다 앞 날짜여야 합니다.' },
        ]),
      }),
    );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });

    await submitTarget(user, '2026-12-11');
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '실행' }),
    );

    expect(await screen.findByText('기준일은 오늘보다 앞 날짜여야 합니다.')).toBeVisible();
    expect(screen.getByLabelText('기준일')).toHaveAccessibleDescription(
      '기준일은 오늘보다 앞 날짜여야 합니다.',
    );
    expect(queryAnyDialog()).toBeNull();
  });

  it('[BAT-01] Given BatchExecutionItem 목록, When 렌더, Then 행에 id, targetDate, status 배지(실행 중/완료/실패), startedAt, endedAt과 steps(name, status, readCount, writeCount)가 name 순서대로 보인다', async () => {
    enter();
    await screen.findByText('41');

    const done = within(screen.getByRole('row', { name: /^41 / }));
    expect(done.getByText('41')).toBeVisible();
    expect(done.getByText('2026-12-10')).toBeVisible();
    expect(within(done.getAllByRole('cell')[2]).getByText('완료')).toBeVisible();
    expect(done.getByText('2026-12-11 00:05')).toBeVisible();
    expect(done.getByText('2026-12-11 00:06')).toBeVisible();
    const steps = done.getAllByRole('listitem').map((item) => item.textContent);
    expect(steps).toEqual([
      'CLOSE_RECRUITING 완료 읽기 3 쓰기 3',
      'AUTO_ATTENDANCE 완료 읽기 12 쓰기 10',
      'STATS 완료 읽기 17 쓰기 17',
    ]);

    const running = within(screen.getByRole('row', { name: /^42 / }));
    expect(within(running.getAllByRole('cell')[2]).getByText('실행 중')).toBeVisible();
    expect(running.getAllByRole('cell').at(4)).toHaveTextContent('-');
    expect(
      within(within(screen.getByRole('row', { name: /^40 / })).getAllByRole('cell')[2]).getByText(
        '실패',
      ),
    ).toBeVisible();
  });

  it('[BAT-01] Given skipCount가 1 이상인 Step과 0인 Step, When 렌더, Then 1 이상인 Step에만 " 건너뜀 {수}"가 붙는다', async () => {
    const skipped = {
      id: 43,
      targetDate: '2026-12-11',
      status: 'COMPLETED',
      startedAt: '2026-12-12T00:05:00+09:00',
      endedAt: '2026-12-12T00:06:00+09:00',
      steps: [
        {
          name: 'AUTO_ATTENDANCE',
          status: 'COMPLETED',
          readCount: 3,
          writeCount: 2,
          skipCount: 1,
        },
        { name: 'GRADE', status: 'COMPLETED', readCount: 4, writeCount: 4, skipCount: 0 },
      ],
    } satisfies components['schemas']['BatchExecutionItem'];
    enter(batchApi({ content: [skipped] }));
    await screen.findByText('43');

    const row = within(screen.getByRole('row', { name: /^43 / }));
    const steps = row.getAllByRole('listitem').map((item) => item.textContent);
    expect(steps).toEqual([
      'AUTO_ATTENDANCE 완료 읽기 3 쓰기 2 건너뜀 1',
      'GRADE 완료 읽기 4 쓰기 4',
    ]);
  });

  it('[BAT-01] Given 이력 0건, When 렌더, Then "실행 이력이 없어요."다', async () => {
    enter(batchApi({ content: [] }));

    expect(await screen.findByText('실행 이력이 없어요.')).toBeVisible();
  });

  it('[BAT-01] Given URL page=2, When 렌더, Then GET /api/admin/batch/executions에 page=1이다', async () => {
    const { fetchMock } = enter(batchApi(), '/admin/batch?page=2');
    await screen.findByText('41');

    const [line] = listRequests(fetchMock);
    expect(new URLSearchParams(line?.split('?')[1]).get('page')).toBe('1');
  });
});

describe('관리자 배치 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[BAT-01] Given 받은 실행 기록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter();
    await screen.findByText('41');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByText('41')).toBeVisible();
  });
});
