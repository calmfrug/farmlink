import { act, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { hasQuery, currentLocation, json, renderAt, type ApiHandler } from '../../testing/session';
import type { components } from '../../api/schema';

type Item = components['schemas']['NotificationItem'];

function item(id: number, read = false): Item {
  return {
    id,
    type: 'APPLICATION_RECEIVED',
    message: `알림 ${id}`,
    jobPostId: null,
    read,
    createdAt: '2099-12-15T09:30:00+09:00',
  };
}

type Held = { settle: (status: number) => void };

function fakeServer(items: Item[], pageSize = 20) {
  const reads: Held[] = [];
  const readAlls: Held[] = [];
  const lists: Array<() => void> = [];
  let holdLists = false;

  function respondList(url: string): Promise<Response> {
    const page = Number(new URLSearchParams(url.split('?')[1]).get('page') ?? '0');
    const content = items.slice(page * pageSize, (page + 1) * pageSize).map((i) => ({ ...i }));
    const body = {
      content,
      page,
      size: pageSize,
      totalElements: items.length,
      totalPages: Math.ceil(items.length / pageSize),
    } satisfies components['schemas']['PageResponseNotificationItem'];
    if (!holdLists) {
      return Promise.resolve(json(200, body));
    }
    return new Promise((resolve) => lists.push(() => resolve(json(200, body))));
  }

  const handle: ApiHandler = ({ method, url }) => {
    if (method === 'GET' && hasQuery(url, '/api/notifications')) {
      return respondList(url);
    }
    if (method === 'GET' && url === '/api/notifications/unread-count') {
      return Promise.resolve(json(200, { count: items.filter((i) => !i.read).length }));
    }
    const single = /^\/api\/notifications\/(\d+)\/read$/.exec(url);
    if (method === 'POST' && single !== null) {
      return new Promise((resolve) =>
        reads.push({
          settle: (status) => {
            if (status === 200) {
              const target = items.find((i) => i.id === Number(single[1]));
              if (target !== undefined) {
                target.read = true;
              }
            }
            resolve(
              status === 200
                ? json(200, item(Number(single[1]), true))
                : json(status, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
            );
          },
        }),
      );
    }
    if (method === 'POST' && url === '/api/notifications/read-all') {
      return new Promise((resolve) =>
        readAlls.push({
          settle: (status) => {
            if (status === 200) {
              items.forEach((i) => {
                i.read = true;
              });
            }
            resolve(
              status === 200
                ? new Response(null, { status: 204 })
                : json(status, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
            );
          },
        }),
      );
    }
    return undefined;
  };

  return {
    handle,
    reads,
    readAlls,
    lists,
    holdLists: (hold: boolean) => {
      holdLists = hold;
    },
  };
}

const FAILURE_TOAST = '읽음으로 표시하지 못했어요. 다시 시도해 주세요.';

function enter(server: ReturnType<typeof fakeServer>, path = '/my/notifications') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle: server.handle });
}

function badge(count: number): Promise<HTMLElement> {
  return screen.findByRole('link', { name: `알림 안 읽은 알림 ${count}개` });
}

function noBadge(): void {
  expect(screen.queryByRole('link', { name: /안 읽은 알림/ })).not.toBeInTheDocument();
}

async function row(id: number): Promise<HTMLElement> {
  const found = (await screen.findByText(`알림 ${id}`)).closest('button');
  if (found === null) {
    throw new Error(`알림 ${id} 행이 없습니다.`);
  }
  return found;
}

function isNew(element: HTMLElement): boolean {
  return element.textContent?.includes('새 알림') === true;
}

describe('알림 읽음 낙관적 갱신', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[NOT-01] Given 읽음 응답이 오기 전, When 행 클릭, Then 그 행이 읽음으로 보이고 안 읽은 수가 줄어 있다', async () => {
    const server = fakeServer([item(1), item(2)]);
    enter(server);
    await badge(2);

    await userEvent.click(await row(1));

    expect(isNew(await row(2))).toBe(true);
    await waitFor(async () => expect(isNew(await row(1))).toBe(false));
    await badge(1);
    expect(server.reads).toHaveLength(1);
  });

  it('[NOT-01] Given 이동할 경로가 있는 안 읽은 행의 읽음 응답이 오기 전, When 클릭, Then 응답을 기다리지 않고 이동한다', async () => {
    const server = fakeServer([{ ...item(1), type: 'APPLICATION_ACCEPTED' }]);
    enter(server);

    await userEvent.click(await row(1));

    await waitFor(() => expect(currentLocation()).toBe('/my/applications'));
    expect(server.reads).toHaveLength(1);
  });

  it('[NOT-01] Given 읽음 요청이 실패, When 응답, Then 행과 안 읽은 수가 되돌아오고 오류 토스트가 보인다', async () => {
    const server = fakeServer([item(1), item(2)]);
    enter(server);
    await badge(2);
    await userEvent.click(await row(1));
    await badge(1);
    server.holdLists(true);

    act(() => {
      server.reads[0].settle(500);
    });

    expect(await screen.findByText(FAILURE_TOAST)).toBeVisible();
    await badge(2);
    expect(isNew(await row(1))).toBe(true);
  });

  it('[NOT-01] Given 클릭 때 진행 중이던 목록 재조회, When 옛 응답이 도착, Then 읽음 표시가 되돌아오지 않는다', async () => {
    const server = fakeServer([item(1), item(2)]);
    const { client } = enter(server);
    await badge(2);
    await row(1);
    server.holdLists(true);
    void client.invalidateQueries({ queryKey: ['notifications', 'list'] });
    await waitFor(() => expect(server.lists).toHaveLength(1));

    await userEvent.click(await row(1));
    act(() => {
      server.lists.forEach((release) => release());
    });

    await waitFor(() => expect(client.isFetching({ queryKey: ['notifications', 'list'] })).toBe(0));
    expect(isNew(await row(1))).toBe(false);
    await badge(1);
  });

  it.each([
    ['한 건이 실패하고 모두 읽음이 성공', 500, 200, [1, 2], []],
    ['한 건이 성공하고 모두 읽음이 실패', 200, 500, [1], [2]],
  ] as const)(
    '[NOT-01] Given 한 건 읽음과 모두 읽음이 겹침, When %s, Then 마지막 재조회의 서버 값으로 끝난다',
    async (_name, singleStatus, allStatus, expectedRead, expectedUnread) => {
      const server = fakeServer([item(1), item(2)]);
      enter(server);
      await badge(2);
      await userEvent.click(await row(1));
      await userEvent.click(await screen.findByRole('button', { name: '모두 읽음' }));
      await waitFor(() => expect(server.readAlls).toHaveLength(1));

      act(() => {
        server.reads[0].settle(singleStatus);
      });
      act(() => {
        server.readAlls[0].settle(allStatus);
      });

      await waitFor(async () => {
        for (const id of expectedRead) {
          expect(isNew(await row(id))).toBe(false);
        }
        for (const id of expectedUnread) {
          expect(isNew(await row(id))).toBe(true);
        }
      });
      if (expectedUnread.length === 0) {
        noBadge();
      } else {
        await badge(expectedUnread.length);
      }
    },
  );

  it('[NOT-01] Given 모두 읽음이 실패하고 그 사이 서버에서 한 건이 읽힘, When 응답, Then 재조회한 서버 값으로 끝난다', async () => {
    const items = [item(1), item(2), item(3)];
    const server = fakeServer(items);
    enter(server);
    await badge(3);
    await userEvent.click(await screen.findByRole('button', { name: '모두 읽음' }));
    await waitFor(() => expect(server.readAlls).toHaveLength(1));
    items[0].read = true;

    act(() => {
      server.readAlls[0].settle(500);
    });

    expect(await screen.findByText(FAILURE_TOAST)).toBeVisible();
    await badge(2);
    await waitFor(async () => expect(isNew(await row(1))).toBe(false));
    expect(isNew(await row(2))).toBe(true);
  });

  it('[NOT-01] Given 여러 쪽이 캐시에 있음, When 모두 읽음 응답이 오기 전, Then 캐시된 모든 쪽이 읽음이고 개수는 0이다', async () => {
    const items = Array.from({ length: 25 }, (_, index) => item(index + 1));
    const server = fakeServer(items);
    const { client } = enter(server);
    await badge(25);
    await row(1);
    await userEvent.click(await screen.findByRole('button', { name: '2 페이지로 이동' }));
    await row(21);

    await userEvent.click(await screen.findByRole('button', { name: '모두 읽음' }));

    const pages = client.getQueriesData<{ content: Array<{ read: boolean }> }>({
      queryKey: ['notifications', 'list'],
    });
    expect(pages).toHaveLength(2);
    for (const [, data] of pages) {
      expect(data?.content.every((entry) => entry.read)).toBe(true);
    }
    expect(client.getQueryData(['notifications', 'unreadCount'])).toBe(0);
  });
});
