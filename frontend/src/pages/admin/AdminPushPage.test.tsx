import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  hasQuery,
  json,
  queryAnyDialog,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';
import type { FieldError } from '../../api/apiError';

const SUMMARY = {
  pending: 3,
  sent: 10,
  skipped: 1,
  failed: 2,
} satisfies components['schemas']['OutboxSummary'];

const FAILED_ITEM = {
  id: 21,
  notificationId: 100,
  memberId: 9,
  type: 'GRADE_UP',
  message: '등급이 올랐어요.',
  status: 'FAILED',
  attemptCount: 2,
  sendAfter: '2026-12-16T09:00:00+09:00',
  nextAttemptAt: '2026-12-16T09:05:00+09:00',
  lastError: 'Timeout',
  sentAt: null,
  createdAt: '2026-12-16T09:00:00+09:00',
} satisfies components['schemas']['OutboxItem'];

const SENT_ITEM = {
  ...FAILED_ITEM,
  id: 22,
  type: 'GRADE_DOWN',
  message: null,
  status: 'SENT',
  attemptCount: 1,
  lastError: null,
  sentAt: '2026-12-16T09:01:00+09:00',
} satisfies components['schemas']['OutboxItem'];

const INVALID_STATE_MESSAGE = '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.';
const NOT_FOUND_MESSAGE = '요청한 내용을 찾을 수 없어요';

type Sent = { method: string; url: string; body: unknown };

function page<T>(content: readonly T[], totalElements = content.length, totalPages = 1) {
  return { content: [...content], page: 0, size: 20, totalElements, totalPages };
}

function failure(status: number, code: ErrorCode, fieldErrors: readonly FieldError[] = []) {
  return () => json(status, { code, message: '', fieldErrors });
}

function pushApi({
  content = [FAILED_ITEM],
  list,
  summary = () => json(200, SUMMARY),
  retry = () => json(200, { ...FAILED_ITEM, status: 'PENDING', attemptCount: 0, lastError: null }),
  sent = [],
}: {
  content?:
    | readonly components['schemas']['OutboxItem'][]
    | (() => readonly components['schemas']['OutboxItem'][]);
  list?: () => Response;
  summary?: () => Response;
  retry?: () => Response;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url === '/api/admin/push-outbox/summary') {
      return Promise.resolve(summary());
    }
    if (method === 'GET' && hasQuery(url, '/api/admin/push-outbox')) {
      if (list !== undefined) {
        return Promise.resolve(list());
      }
      const items = typeof content === 'function' ? content() : content;
      return Promise.resolve(json(200, page(items)));
    }
    if (method === 'POST' && /^\/api\/admin\/push-outbox\/\d+\/retry$/.test(url)) {
      sent.push(request);
      return Promise.resolve(retry());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler = pushApi(), path = '/admin/push') {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle });
}

function listRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) => line.startsWith('GET /api/admin/push-outbox?'));
}

function summaryRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) => line === 'GET /api/admin/push-outbox/summary');
}

function paramsOf(line: string | undefined): URLSearchParams {
  return new URLSearchParams(line?.split('?')[1] ?? '');
}

describe('관리자 외부 알림 발송 현황', () => {
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[NOT-05] Given 실패 목록에서 다시 보낸 알림, When 10초가 지나 다시 실패로 끝남, Then 저절로 요약과 목록에 나오고 그 뒤에는 조회하지 않는다', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    const user = userEvent.setup();
    const sent: Sent[] = [];
    let finished = false;
    const { fetchMock } = enter(
      pushApi({
        sent,
        content: () => {
          if (sent.length === 0) {
            return [FAILED_ITEM];
          }
          return finished ? [{ ...FAILED_ITEM, lastError: '구독 만료' }] : [];
        },
        summary: () =>
          json(200, { ...SUMMARY, pending: sent.length > 0 && !finished ? 1 : 0, failed: 2 }),
      }),
    );
    await user.click(await screen.findByRole('button', { name: '다시 보내기' }));
    await user.click(
      within(await screen.findByRole('alertdialog')).getByRole('button', { name: '다시 보내기' }),
    );
    const waiting = within(screen.getByRole('region', { name: '대기' }));
    expect(await waiting.findByText('1')).toBeVisible();
    expect(await screen.findByText('해당하는 발송 기록이 없어요.')).toBeVisible();

    finished = true;
    act(() => {
      vi.advanceTimersByTime(10_000);
    });

    expect(await screen.findByText('구독 만료')).toBeVisible();
    expect(await waiting.findByText('0')).toBeVisible();
    const before = requestsOf(fetchMock).length;
    act(() => {
      vi.advanceTimersByTime(60_000);
    });
    expect(requestsOf(fetchMock)).toHaveLength(before);
  });

  it('[NOT-05] Given 관리자가 /admin/push를 열음, When 렌더, Then 최근 7일 안내와 요약 네 숫자와 FAILED 목록이 보이고 상태 선택을 바꾸면 status 쿼리로 다시 조회한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter();
    await screen.findByText('등급이 올랐어요.');

    expect(
      screen.getAllByRole('region').map((region) => region.getAttribute('aria-label')),
    ).toEqual(['대기', '완료', '건너뜀', '실패']);
    expect(within(screen.getByRole('region', { name: '대기' })).getByText('3')).toBeVisible();
    expect(within(screen.getByRole('region', { name: '완료' })).getByText('10')).toBeVisible();
    expect(within(screen.getByRole('region', { name: '건너뜀' })).getByText('1')).toBeVisible();
    expect(within(screen.getByRole('region', { name: '실패' })).getByText('2')).toBeVisible();
    expect(screen.getByText('최근 7일 동안 보낼 차례가 된 알림이에요.')).toBeVisible();

    const row = within(screen.getByRole('row', { name: /등급이 올랐어요/ }));
    expect(row.getByText('21')).toBeVisible();
    expect(row.getByText('실패')).toBeVisible();
    expect(row.getByRole('button', { name: '다시 보내기' })).toBeVisible();
    expect(row.getByText('GRADE_UP')).toBeVisible();
    expect(row.getByText('등급이 올랐어요.')).toBeVisible();
    expect(row.getByText('9')).toBeVisible();
    expect(row.getByText('2')).toBeVisible();
    expect(row.getByText('Timeout')).toBeVisible();
    expect(row.getByText('2026-12-16 09:00')).toBeVisible();

    expect(Object.fromEntries(paramsOf(listRequests(fetchMock)[0]))).toEqual({
      page: '0',
      status: 'FAILED',
    });
    await waitFor(() => expect(summaryRequests(fetchMock)).toHaveLength(1));

    const filter = within(screen.getByRole('radiogroup', { name: '상태' }));
    expect(filter.getByRole('radio', { name: '실패' })).toBeChecked();

    await user.click(filter.getByRole('radio', { name: '전체' }));
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    expect(Object.fromEntries(paramsOf(listRequests(fetchMock)[1]))).toEqual({ page: '0' });

    await user.click(filter.getByRole('radio', { name: '완료' }));
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(3));
    expect(Object.fromEntries(paramsOf(listRequests(fetchMock)[2]))).toEqual({
      page: '0',
      status: 'SENT',
    });
  });

  it('[NOT-05] Given URL page=2, When 상태를 바꿈, Then page가 지워지고 그 status로 처음부터 조회한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(pushApi(), '/admin/push?page=2');
    await screen.findByText('등급이 올랐어요.');

    expect(Object.fromEntries(paramsOf(listRequests(fetchMock)[0]))).toEqual({
      page: '1',
      status: 'FAILED',
    });

    const filter = within(screen.getByRole('radiogroup', { name: '상태' }));
    await user.click(filter.getByRole('radio', { name: '완료' }));

    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    expect(Object.fromEntries(paramsOf(listRequests(fetchMock)[1]))).toEqual({
      page: '0',
      status: 'SENT',
    });
  });

  it('[NOT-05] Given FAILED가 아닌 행과 message·lastError가 null인 행, When 렌더, Then [다시 보내기]가 없고 빈 문구와 오류는 "-"다', async () => {
    enter(pushApi({ content: [FAILED_ITEM, SENT_ITEM] }));
    await screen.findByText('등급이 올랐어요.');

    const row = within(screen.getByRole('row', { name: /^22 / }));
    expect(row.queryByRole('button')).toBeNull();
    const cells = row.getAllByRole('cell');
    expect(cells[4]).toHaveTextContent('-');
    expect(cells[7]).toHaveTextContent('-');
    expect(
      within(screen.getByRole('row', { name: /^21 / })).getByRole('button', {
        name: '다시 보내기',
      }),
    ).toBeVisible();
  });

  it('[NOT-05] Given FAILED 행의 [다시 보내기], When 확인 모달에서 확인, Then POST /api/admin/push-outbox/{id}/retry가 가고 토스트 "다시 보내기를 예약했어요" 뒤 요약과 목록을 새로고침한다. FAILED가 아닌 행에는 버튼이 없다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { fetchMock } = enter(pushApi({ content: [FAILED_ITEM, SENT_ITEM], sent }));
    await screen.findByText('등급이 올랐어요.');
    await waitFor(() => expect(summaryRequests(fetchMock)).toHaveLength(1));

    const failedRow = within(screen.getByRole('row', { name: /^21 / }));
    const sentRow = within(screen.getByRole('row', { name: /^22 / }));
    expect(sentRow.queryByRole('button')).toBeNull();

    await user.click(failedRow.getByRole('button', { name: '다시 보내기' }));
    const dialog = within(screen.getByRole('alertdialog', { name: '다시 보낼까요?' }));
    expect(screen.getByRole('alertdialog', { name: '다시 보낼까요?' })).toHaveAccessibleDescription(
      '푸시를 다시 보내요. 결과는 이 목록에 나와요.',
    );
    await user.click(dialog.getByRole('button', { name: '다시 보내기' }));

    expect(await screen.findByText('다시 보내기를 예약했어요')).toBeVisible();
    expect(sent).toHaveLength(1);
    expect(sent[0]).toMatchObject({
      method: 'POST',
      url: '/api/admin/push-outbox/21/retry',
    });
    expect(sent[0]?.body).toBeUndefined();
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    await waitFor(() => expect(summaryRequests(fetchMock)).toHaveLength(2));
    await waitFor(() => expect(queryAnyDialog()).toBeNull());
  });

  it('[NOT-05] Given 다시 보내기가 409를 돌려줌, When 확인, Then 오류 토스트 뒤 목록을 새로고침한다. 목록이 비면 "해당하는 발송 기록이 없어요."가 보인다', async () => {
    const user = userEvent.setup();
    let content: readonly components['schemas']['OutboxItem'][] = [FAILED_ITEM];
    const { fetchMock } = enter(
      pushApi({
        content: () => content,
        retry: () => {
          content = [];
          return json(409, { code: 'INVALID_STATE', message: '', fieldErrors: [] });
        },
      }),
    );
    await screen.findByText('등급이 올랐어요.');
    await waitFor(() => expect(summaryRequests(fetchMock)).toHaveLength(1));

    await user.click(
      within(screen.getByRole('row', { name: /^21 / })).getByRole('button', {
        name: '다시 보내기',
      }),
    );
    await user.click(
      within(screen.getByRole('alertdialog', { name: '다시 보낼까요?' })).getByRole('button', {
        name: '다시 보내기',
      }),
    );

    expect(await screen.findByText(INVALID_STATE_MESSAGE)).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    await waitFor(() => expect(summaryRequests(fetchMock)).toHaveLength(2));
    expect(await screen.findByText('해당하는 발송 기록이 없어요.')).toBeVisible();
    await waitFor(() => expect(queryAnyDialog()).toBeNull());
  });

  it('[NOT-05] Given 다시 보내기가 404 NOT_FOUND, When 확인, Then 오류 토스트 뒤 요약과 목록을 새로고침한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(pushApi({ retry: failure(404, 'NOT_FOUND') }));
    await screen.findByText('등급이 올랐어요.');
    await waitFor(() => expect(summaryRequests(fetchMock)).toHaveLength(1));

    await user.click(
      within(screen.getByRole('row', { name: /^21 / })).getByRole('button', {
        name: '다시 보내기',
      }),
    );
    await user.click(
      within(screen.getByRole('alertdialog', { name: '다시 보낼까요?' })).getByRole('button', {
        name: '다시 보내기',
      }),
    );

    expect(await screen.findByText(NOT_FOUND_MESSAGE)).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    await waitFor(() => expect(summaryRequests(fetchMock)).toHaveLength(2));
    await waitFor(() => expect(queryAnyDialog()).toBeNull());
  });

  it('[NOT-05] Given 0건, When 렌더, Then "해당하는 발송 기록이 없어요."다', async () => {
    enter(pushApi({ content: [] }));

    expect(await screen.findByText('해당하는 발송 기록이 없어요.')).toBeVisible();
  });

  it('[NOT-05] Given 현재 페이지가 비었고 totalElements가 0보다 큼, When 렌더, Then 표를 감추고 페이지 이동만 보인다', async () => {
    enter(
      pushApi({
        list: () => json(200, { content: [], page: 1, size: 20, totalElements: 5, totalPages: 3 }),
      }),
      '/admin/push?page=2',
    );

    expect(await screen.findByRole('navigation', { name: '페이지' })).toBeVisible();
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    expect(screen.queryByText('해당하는 발송 기록이 없어요.')).not.toBeInTheDocument();
  });

  it('[NOT-05] Given 요약 조회만 실패, When 렌더, Then 요약 자리에만 영역 오류와 [다시 시도]가 보이고 목록은 보인다', async () => {
    const user = userEvent.setup();
    let failing = true;
    const { fetchMock } = enter(
      pushApi({
        summary: () =>
          failing
            ? json(400, { code: 'INVALID_INPUT', message: '', fieldErrors: [] })
            : json(200, SUMMARY),
      }),
    );

    expect(await screen.findByRole('button', { name: '다시 시도' })).toBeVisible();
    expect(screen.queryByRole('region', { name: '대기' })).toBeNull();
    expect(await screen.findByText('등급이 올랐어요.')).toBeVisible();

    failing = false;
    await user.click(screen.getByRole('button', { name: '다시 시도' }));

    expect(await screen.findByRole('region', { name: '대기' })).toBeVisible();
    expect(within(screen.getByRole('region', { name: '대기' })).getByText('3')).toBeVisible();
    await waitFor(() => expect(summaryRequests(fetchMock).length).toBeGreaterThanOrEqual(2));
  });
});

describe('관리자 외부 알림 발송 현황 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[NOT-05] Given 받은 요약과 발송 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter();
    await screen.findByText('등급이 올랐어요.');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(2));
    expect(screen.getByText('등급이 올랐어요.')).toBeVisible();
  });
});
