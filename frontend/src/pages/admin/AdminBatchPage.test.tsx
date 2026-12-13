import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { json, renderAt, requestsOf, type ApiHandler, queryAnyDialog } from '../../testing/session';

const DONE = {
  id: 41,
  targetDate: '2026-12-10',
  status: 'COMPLETED',
  startedAt: '2026-12-11T00:05:00+09:00',
  endedAt: '2026-12-11T00:06:30+09:00',
  steps: [
    { name: 'CLOSE_RECRUITING', status: 'COMPLETED', readCount: 3, writeCount: 3 },
    { name: 'AUTO_ATTENDANCE', status: 'COMPLETED', readCount: 12, writeCount: 10 },
    { name: 'STATS', status: 'COMPLETED', readCount: 17, writeCount: 17 },
  ],
};

const RUNNING = {
  id: 42,
  targetDate: '2026-12-11',
  status: 'STARTED',
  startedAt: '2026-12-12T00:05:00+09:00',
  endedAt: null,
  steps: [{ name: 'CLOSE_RECRUITING', status: 'STARTED', readCount: 0, writeCount: 0 }],
};

const FAILED = {
  id: 40,
  targetDate: '2026-12-09',
  status: 'FAILED',
  startedAt: '2026-12-10T00:05:00+09:00',
  endedAt: '2026-12-10T00:05:10+09:00',
  steps: [{ name: 'GRADE', status: 'FAILED', readCount: 5, writeCount: 0 }],
};

const TARGET_MESSAGE = '기준일은 오늘보다 앞 날짜로 고르세요.';
const INVALID_STATE_MESSAGE = '현재 상태에서는 처리할 수 없습니다. 화면을 새로 불러왔습니다.';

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

function batchApi({
  content = [RUNNING, DONE, FAILED],
  run = () => json(200, RUNNING),
  sent = [],
}: {
  content?: readonly unknown[];
  run?: () => Response;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url.startsWith('/api/admin/batch/executions?')) {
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

function failure(status: number, code: string, fieldErrors: unknown[] = []) {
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

    expect(await screen.findByText('배치를 실행했습니다.')).toBeVisible();
    expect(sent).toHaveLength(1);
    expect(sent[0]?.body).toEqual({ targetDate: '2026-12-11' });
    const keys = invalidate.mock.calls.map(([filter]) => filter?.queryKey);
    expect(keys).toContainEqual(['admin', 'batch']);
    expect(keys).toContainEqual(['admin', 'stats']);
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    expect(queryAnyDialog()).toBeNull();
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
    expect(done.getByText('완료', { selector: 'td > span > span' })).toBeVisible();
    expect(done.getByText('2026-12-11 00:05')).toBeVisible();
    expect(done.getByText('2026-12-11 00:06')).toBeVisible();
    const steps = done.getAllByRole('listitem').map((item) => item.textContent);
    expect(steps).toEqual([
      'CLOSE_RECRUITING 완료 읽기 3 쓰기 3',
      'AUTO_ATTENDANCE 완료 읽기 12 쓰기 10',
      'STATS 완료 읽기 17 쓰기 17',
    ]);

    const running = within(screen.getByRole('row', { name: /^42 / }));
    expect(running.getByText('실행 중', { selector: 'td > span > span' })).toBeVisible();
    expect(running.getAllByRole('cell').at(4)).toHaveTextContent('-');
    expect(
      within(screen.getByRole('row', { name: /^40 / })).getByText('실패', {
        selector: 'td > span > span',
      }),
    ).toBeVisible();
  });

  it('[BAT-01] Given 이력 0건, When 렌더, Then "실행 이력이 없습니다."다', async () => {
    enter(batchApi({ content: [] }));

    expect(await screen.findByText('실행 이력이 없습니다.')).toBeVisible();
  });

  it('[BAT-01] Given URL page=2, When 렌더, Then GET /api/admin/batch/executions에 page=1이다', async () => {
    const { fetchMock } = enter(batchApi(), '/admin/batch?page=2');
    await screen.findByText('41');

    const [line] = listRequests(fetchMock);
    expect(new URLSearchParams(line?.split('?')[1]).get('page')).toBe('1');
  });
});
