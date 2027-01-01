import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { setNavigator } from '../../api/client';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  hasQuery,
  currentLocation,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';

const UNREAD_ITEM = {
  id: 1,
  type: 'APPLICATION_ACCEPTED',
  message: '"사과 수확" 공고 지원이 수락되었습니다.',
  jobPostId: 101,
  applicationId: 7,
  read: false,
  createdAt: '2099-12-15T09:30:00+09:00',
} satisfies components['schemas']['NotificationItem'];

const READ_ITEM = {
  id: 2,
  type: 'JOB_HIDDEN',
  message: '"배 적과" 공고를 관리자가 내렸습니다. 사유를 확인해 주세요.',
  jobPostId: 102,
  read: true,
  createdAt: '2099-12-14T08:00:00+09:00',
} satisfies components['schemas']['NotificationItem'];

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

type Options = {
  hangListAfterRead?: boolean;
  hangRead?: boolean;
  countStatus?: number;
  items?: readonly components['schemas']['NotificationItem'][];
  count?: number;
  readStatus?: number;
  sent?: Sent[];
};

function notificationsApi({
  items = [UNREAD_ITEM, READ_ITEM],
  count = 1,
  readStatus = 200,
  sent = [],
  hangListAfterRead = false,
  hangRead = false,
  countStatus = 200,
}: Options = {}): ApiHandler {
  let readDone = false;
  return (request) => {
    const { method, url } = request;
    if (url.startsWith('/api/notifications')) {
      sent.push(request);
    }
    if (method === 'GET' && hasQuery(url, '/api/notifications')) {
      if (hangListAfterRead && readDone) {
        return new Promise<Response>(() => undefined);
      }
      return Promise.resolve(json(200, page(items)));
    }
    if (method === 'GET' && url === '/api/notifications/unread-count') {
      if (countStatus !== 200) {
        return Promise.resolve(
          json(countStatus, { code: 'FORBIDDEN', message: '', fieldErrors: [] }),
        );
      }
      return Promise.resolve(json(200, { count }));
    }
    if (method === 'POST' && /^\/api\/notifications\/\d+\/read$/.test(url)) {
      if (hangRead) {
        return new Promise<Response>(() => undefined);
      }
      readDone = true;
      return Promise.resolve(
        readStatus === 200
          ? json(200, { ...UNREAD_ITEM, read: true })
          : json(readStatus, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
      );
    }
    if (method === 'POST' && url === '/api/notifications/read-all') {
      return Promise.resolve(new Response(null, { status: 204 }));
    }
    if (url === '/api/applications/mine' || hasQuery(url, '/api/applications/mine')) {
      return Promise.resolve(json(200, page([])));
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/my/notifications') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

async function rowOf(message: string): Promise<HTMLElement> {
  const row = (await screen.findByText(message)).closest('button');
  if (row === null) {
    throw new Error(`${message} 행이 없습니다.`);
  }
  return row;
}

describe('알림 /my/notifications', () => {
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[NOT-01] Given NotificationItem 목록, When 렌더, Then 행에 message와 받은 시각이 보이고 read가 false인 행만 "새 알림" 글자가 있다', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2099-12-15T12:00:00+09:00'));
    enter(notificationsApi());

    const unread = within(await rowOf(UNREAD_ITEM.message));
    expect(unread.getByText('09:30')).toBeVisible();
    expect(unread.getByText('새 알림')).toBeVisible();
    const read = within(await rowOf(READ_ITEM.message));
    expect(read.getByText('08:00')).toBeVisible();
    expect(read.queryByText('새 알림')).not.toBeInTheDocument();
  });

  it('[NOT-01] Given 오늘, 어제, 지난주 알림, When 렌더, Then 세 묶음의 제목 아래에 나뉘고 순서는 최신순이다', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-15T00:30:00+09:00'));
    const received = [
      '2026-12-15T00:10:00+09:00',
      '2026-12-15T00:00:00+09:00',
      '2026-12-14T23:59:00+09:00',
      '2026-12-14T00:00:00+09:00',
      '2026-12-13T23:59:00+09:00',
      '2026-12-08T09:00:00+09:00',
    ];
    enter(
      notificationsApi({
        items: received.map((createdAt, index) => ({
          ...READ_ITEM,
          id: index + 1,
          message: `알림 ${index + 1}`,
          createdAt,
        })),
      }),
    );

    await screen.findByText('알림 1');
    expect(screen.getAllByRole('heading', { level: 2 }).map((h) => h.textContent)).toEqual([
      '오늘',
      '어제',
      '그 전',
    ]);
    const rowsOf = (name: string) =>
      within(screen.getByRole('list', { name }))
        .getAllByRole('button')
        .map((button) => button.textContent?.trim());
    expect(rowsOf('오늘')).toEqual(['알림 1 00:10', '알림 2 00:00']);
    expect(rowsOf('어제')).toEqual(['알림 3 23:59', '알림 4 00:00']);
    expect(rowsOf('그 전')).toEqual(['알림 5 2026-12-13 23:59', '알림 6 2026-12-08 09:00']);
  });

  it('[NOT-01] Given read가 false인 행, When 클릭, Then POST /api/notifications/{id}/read 뒤 그 경로로 이동하고 [notifications]가 무효화된다', async () => {
    const { client, fetchMock } = enter(notificationsApi());
    const invalidate = vi.spyOn(client, 'invalidateQueries');

    await userEvent.click(await rowOf(UNREAD_ITEM.message));

    await waitFor(() => expect(currentLocation()).toBe('/my/applications'));
    const requests = requestsOf(fetchMock);
    expect(requests).toContain('POST /api/notifications/1/read');
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['notifications'] });
  });

  it('[NOT-01] Given read가 true인 행, When 클릭, Then 읽음 요청 없이 이동한다', async () => {
    const { fetchMock } = enter(notificationsApi());

    await userEvent.click(await rowOf(READ_ITEM.message));

    await waitFor(() => expect(currentLocation()).toBe('/jobs/102'));
    expect(requestsOf(fetchMock).filter((request) => request.startsWith('POST'))).toEqual([]);
  });

  it('[NOT-02] Given type이 JOB_HIDDEN인 알림, When 알림 목록, Then 내림 문구가 보이고 행을 누르면 /jobs/{jobPostId}로 이동한다', async () => {
    enter(notificationsApi());

    const row = await rowOf('"배 적과" 공고를 관리자가 내렸습니다. 사유를 확인해 주세요.');
    await userEvent.click(row);

    await waitFor(() => expect(currentLocation()).toBe('/jobs/102'));
  });

  it('[NOT-02] Given jobPostId가 null인 SEEKER_POST_BLINDED 알림, When 행 클릭, Then /my/seeker-posts로 이동한다', async () => {
    const message =
      '"사과 수확 경험 많아요" 구직 글에 신고가 접수되어 관리자가 검토하고 있습니다. 검토하는 동안 검색에 나오지 않습니다.';
    enter(
      notificationsApi({
        items: [{ ...READ_ITEM, id: 3, type: 'SEEKER_POST_BLINDED', message, jobPostId: null }],
      }),
    );

    await userEvent.click(await rowOf(message));

    await waitFor(() => expect(currentLocation()).toBe('/my/seeker-posts'));
  });

  it('[NOT-06] Given WORK_REMINDER 알림 행, When 클릭, Then 읽음 요청 뒤 /my/applications로 이동한다', async () => {
    const reminder = {
      ...UNREAD_ITEM,
      id: 5,
      type: 'WORK_REMINDER',
      message: '내일(12/16) "사과 수확" 일이 있어요. 시간과 장소를 확인하세요.',
      jobPostId: 101,
    } satisfies components['schemas']['NotificationItem'];
    const { fetchMock } = enter(notificationsApi({ items: [reminder] }));

    await userEvent.click(await rowOf(reminder.message));

    await waitFor(() => expect(currentLocation()).toBe('/my/applications'));
    expect(requestsOf(fetchMock)).toContain('POST /api/notifications/5/read');
  });

  it('[WTH-02] Given WEATHER_ALERT 알림 행(jobPostId 7), When 클릭, Then 읽음 요청 뒤 /jobs/7로 이동한다', async () => {
    const alert = {
      ...UNREAD_ITEM,
      id: 6,
      type: 'WEATHER_ALERT',
      message: '"사과 수확" 12/10 작업일에 비·눈 예보가 있어요. 공고에서 예보를 확인하세요.',
      jobPostId: 7,
    } satisfies components['schemas']['NotificationItem'];
    const { fetchMock } = enter(notificationsApi({ items: [alert] }));

    await userEvent.click(await rowOf(alert.message));

    await waitFor(() => expect(currentLocation()).toBe('/jobs/7'));
    expect(requestsOf(fetchMock)).toContain('POST /api/notifications/6/read');
  });

  it('[APP-07] Given 알림 목록에 APPLICATION_EXPIRED 알림, When 알림을 누름, Then 읽음 처리 뒤 /my/applications로 이동한다', async () => {
    const expired = {
      ...UNREAD_ITEM,
      id: 4,
      type: 'APPLICATION_EXPIRED',
      message: '"배 적과" 공고 지원이 구인자의 답이 없어 자동으로 취소되었습니다.',
      jobPostId: 7,
    } satisfies components['schemas']['NotificationItem'];
    const { fetchMock } = enter(notificationsApi({ items: [expired] }));

    await userEvent.click(await rowOf(expired.message));

    await waitFor(() => expect(currentLocation()).toBe('/my/applications'));
    expect(requestsOf(fetchMock)).toContain('POST /api/notifications/4/read');
  });

  it('[NOT-02] Given 알림 목록에 APPLICATION_RECRUITING_CLOSED 알림, When 알림을 누름, Then 저장된 문구가 보이고 읽음 처리 뒤 /my/applications로 이동한다', async () => {
    const closed = {
      ...UNREAD_ITEM,
      id: 5,
      type: 'APPLICATION_RECRUITING_CLOSED',
      message: '"배 적과" 공고 지원이 첫 작업일까지 수락되지 않아 자동으로 취소되었습니다.',
      jobPostId: 7,
    } satisfies components['schemas']['NotificationItem'];
    const { fetchMock } = enter(notificationsApi({ items: [closed] }));

    await userEvent.click(await rowOf(closed.message));

    await waitFor(() => expect(currentLocation()).toBe('/my/applications'));
    expect(requestsOf(fetchMock)).toContain('POST /api/notifications/5/read');
  });

  it.each<[components['schemas']['NotificationItem']['type'], string, string]>([
    [
      'BACKFILL_ACCEPTED_TO_WORKER',
      '"배 적과" 공고에 자리가 나서 지원이 자동으로 수락되었습니다. 내 지원에서 구인자 연락처를 확인하세요.',
      '/my/applications',
    ],
    [
      'BACKFILL_ACCEPTED_TO_POSTER',
      '"배 적과" 공고에서 취소된 자리에 대기 지원 2건이 자동으로 수락되었습니다. 지원자 관리에서 확인하세요.',
      '/my/jobs/7/applicants',
    ],
  ])(
    '[NOT-02] Given type이 %s인 알림(공고 id 7), When 행 클릭, Then 저장된 문구가 보이고 %s 경로로 이동한다',
    async (type, message, path) => {
      enter(notificationsApi({ items: [{ ...READ_ITEM, id: 3, type, message, jobPostId: 7 }] }));

      await userEvent.click(await rowOf(message));

      await waitFor(() => expect(currentLocation()).toBe(path));
    },
  );

  it.each([403, 404, 500])(
    '[NOT-01] Given 읽음 요청이 %i, When 행 클릭, Then 알림 경로로 이동하고 오류 토스트가 보인다',
    async (status) => {
      enter(notificationsApi({ readStatus: status }));

      await userEvent.click(await rowOf(UNREAD_ITEM.message));

      await waitFor(() => expect(currentLocation()).toBe('/my/applications'));
      expect(
        await screen.findByText('읽음으로 표시하지 못했어요. 다시 시도해 주세요.'),
      ).toBeVisible();
    },
  );

  it('[NOT-01] Given 읽음 요청이 401, When 행 클릭, Then 로그인 화면으로 이동한다', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    enter(notificationsApi({ readStatus: 401 }));

    await userEvent.click(await rowOf(UNREAD_ITEM.message));

    await waitFor(() =>
      expect(navigate).toHaveBeenCalledWith(expect.stringMatching(/^\/login\?next=/)),
    );
    expect(
      screen.queryByText('읽음으로 표시하지 못했어요. 다시 시도해 주세요.'),
    ).not.toBeInTheDocument();
  });

  it('[NOT-01] Given 안 읽은 개수 2, When [모두 읽음], Then POST /api/notifications/read-all 뒤 토스트와 목록·개수 새로고침이다', async () => {
    const sent: Sent[] = [];
    const { fetchMock } = enter(notificationsApi({ count: 2, sent }));
    const button = await screen.findByRole('button', { name: '모두 읽음' });
    await waitFor(() => expect(button).not.toHaveAttribute('aria-disabled', 'true'));
    const countBefore = requestsOf(fetchMock).filter((r) => r.endsWith('/unread-count')).length;
    const listBefore = sent.filter((r) => r.method === 'GET' && r.url.includes('?')).length;

    await userEvent.click(button);

    expect(await screen.findByText('모두 읽음으로 표시했어요')).toBeVisible();
    expect(requestsOf(fetchMock)).toContain('POST /api/notifications/read-all');
    await waitFor(() => {
      const requests = requestsOf(fetchMock);
      expect(requests.filter((r) => r.endsWith('/unread-count')).length).toBeGreaterThan(
        countBefore,
      );
      expect(sent.filter((r) => r.method === 'GET' && r.url.includes('?')).length).toBeGreaterThan(
        listBefore,
      );
    });
  });

  it('[NOT-01] Given 안 읽은 개수 0, When 렌더, Then [모두 읽음]이 비활성이다', async () => {
    const { fetchMock } = enter(notificationsApi({ count: 0 }));
    const button = await screen.findByRole('button', { name: '모두 읽음' });

    await waitFor(() =>
      expect(requestsOf(fetchMock)).toContain('GET /api/notifications/unread-count'),
    );
    expect(button).toHaveAttribute('aria-disabled', 'true');
  });

  it('[NOT-01] Given 읽음 요청 200 뒤 목록 재조회가 끝나지 않음, When 행 클릭, Then 재조회를 기다리지 않고 이동한다', async () => {
    enter(notificationsApi({ hangListAfterRead: true }));

    await userEvent.click(await rowOf(UNREAD_ITEM.message));

    await waitFor(() => expect(currentLocation()).toBe('/my/applications'));
  });

  it('[NOT-01] Given 안 읽은 행의 읽음 요청이 진행 중, When 다른 행 클릭, Then 그 행의 읽음 요청도 보낸다', async () => {
    const first = {
      ...UNREAD_ITEM,
      type: 'APPLICATION_RECEIVED',
      jobPostId: null,
    } satisfies components['schemas']['NotificationItem'];
    const other = {
      ...first,
      id: 3,
      message: '다른 알림',
    } satisfies components['schemas']['NotificationItem'];
    const { fetchMock } = enter(notificationsApi({ items: [first, other], hangRead: true }));
    const firstRow = await rowOf(first.message);
    const secondRow = await rowOf(other.message);

    await userEvent.click(firstRow);
    await userEvent.click(secondRow);

    expect(requestsOf(fetchMock).filter((r) => r.startsWith('POST'))).toEqual([
      'POST /api/notifications/1/read',
      'POST /api/notifications/3/read',
    ]);
  });

  it('[NOT-01] Given 안 읽은 개수 조회 실패, When 렌더, Then [모두 읽음]이 활성이다', async () => {
    const { fetchMock } = enter(notificationsApi({ countStatus: 403 }));
    const button = await screen.findByRole('button', { name: '모두 읽음' });

    await waitFor(() =>
      expect(requestsOf(fetchMock)).toContain('GET /api/notifications/unread-count'),
    );
    await waitFor(() => expect(button).not.toHaveAttribute('aria-disabled', 'true'));
  });

  it('[NOT-01] Given 0건, When 렌더, Then "알림이 없어요."다', async () => {
    enter(notificationsApi({ items: [], count: 0 }));

    expect(await screen.findByText('알림이 없어요.')).toBeVisible();
  });

  it('[NOT-01] Given URL page=2, When 렌더, Then GET /api/notifications에 page=1을 보낸다', async () => {
    const sent: Sent[] = [];
    enter(notificationsApi({ sent }), '/my/notifications?page=2');
    await screen.findByText(UNREAD_ITEM.message);

    const list = sent.find((request) => hasQuery(request.url, '/api/notifications'));
    expect(new URLSearchParams(list?.url.split('?')[1]).get('page')).toBe('1');
  });
});

describe('알림 /my/notifications 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[NOT-01] Given 받은 알림 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(notificationsApi());
    await screen.findByText(UNREAD_ITEM.message);

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByText(UNREAD_ITEM.message)).toBeVisible();
  });
});
