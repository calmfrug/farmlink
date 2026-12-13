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

const SEEKER = { id: 7, name: '박구직', grade: 'NORMAL', completedCount: 0, noShowCount: 0 };

const OPEN = {
  id: 301,
  title: '사과 따기 가능합니다',
  status: 'OPEN',
  seeker: SEEKER,
  firstAvailableDate: '2026-12-20',
  lastAvailableDate: '2026-12-24',
  availableDayCount: 5,
  createdAt: '2026-12-10T09:30:00+09:00',
};
const CLOSED = { ...OPEN, id: 302, title: '배 포장 가능', status: 'CLOSED' };
const HIDDEN = { ...OPEN, id: 303, title: '내려간 글', status: 'HIDDEN' };

const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';

type Sent = { method: string; url: string; body: unknown };

function page(content: readonly unknown[]) {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function api({
  content = [OPEN, CLOSED, HIDDEN],
  hide = () => json(200, { ...OPEN, status: 'HIDDEN' }),
  sent = [],
  list,
}: {
  content?: readonly unknown[];
  hide?: () => Response;
  sent?: Sent[];
  list?: (call: number) => Response;
} = {}): ApiHandler {
  let calls = 0;
  return (request) => {
    if (request.method === 'GET' && request.url.startsWith('/api/admin/seeker-posts?')) {
      calls += 1;
      return Promise.resolve(list === undefined ? json(200, page(content)) : list(calls));
    }
    if (request.method === 'POST' && request.url === '/api/admin/seeker-posts/301/hide') {
      sent.push(request);
      return Promise.resolve(hide());
    }
    return undefined;
  };
}

function enter(path: string, options?: Parameters<typeof api>[0]) {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle: api(options) });
}

function listRequests(fetchMock: Parameters<typeof requestsOf>[0]): URLSearchParams[] {
  return requestsOf(fetchMock)
    .filter((line) => line.startsWith('GET /api/admin/seeker-posts?'))
    .map((line) => new URLSearchParams(line.split('?')[1] ?? ''));
}

function dialog() {
  return within(screen.getByRole('dialog'));
}

describe('관리자 구직 글 목록', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-05] Given 관리자 목록 응답, When 진입, Then 제목 링크, 작성자, 상태 배지, 날짜, 올린 날이 보이고 OPEN·CLOSED 행에만 [내리기]가 있다', async () => {
    enter('/admin/seeker-posts');
    const link = await screen.findByRole('link', { name: '사과 따기 가능합니다' });

    expect(link).toHaveAttribute('href', '/seekers/301');
    const row = within(screen.getByRole('row', { name: /사과 따기 가능합니다/ }));
    expect(row.getByText('박구직')).toBeVisible();
    expect(row.getByText('게시중')).toBeVisible();
    expect(row.getByText('2026-12-20 ~ 2026-12-24')).toBeVisible();
    expect(row.getByText('2026-12-10')).toBeVisible();
    expect(row.getByRole('button', { name: '내리기' })).toBeVisible();
    expect(
      within(screen.getByRole('row', { name: /배 포장 가능/ })).getByRole('button', {
        name: '내리기',
      }),
    ).toBeVisible();
    expect(within(screen.getByRole('row', { name: /내려간 글/ })).queryByRole('button')).toBeNull();
  });

  it('[SEK-05] Given 0건, When 진입, Then 빈 상태 문구가 보인다', async () => {
    enter('/admin/seeker-posts', { content: [] });

    expect(await screen.findByText('조건에 맞는 구직 글이 없어요.')).toBeVisible();
  });

  it('[SEK-05] Given [내리기], When 사유 없이 확인, Then 필수 문구가 보이고 요청을 보내지 않는다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter('/admin/seeker-posts', { sent });

    const row = within(await screen.findByRole('row', { name: /사과 따기 가능합니다/ }));
    await user.click(row.getByRole('button', { name: '내리기' }));
    expect(dialog().getByText('구직 글을 내릴까요?')).toBeVisible();
    await user.click(dialog().getByRole('button', { name: '내리기' }));

    expect(await dialog().findByText(REQUIRED)).toBeVisible();
    expect(sent).toEqual([]);
  });

  it('[SEK-05] Given 사유를 넣고 확인, When 내리기, Then POST hide 뒤 토스트와 목록 새로고침이다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { fetchMock } = enter('/admin/seeker-posts', { sent });

    const row = within(await screen.findByRole('row', { name: /사과 따기 가능합니다/ }));
    await user.click(row.getByRole('button', { name: '내리기' }));
    await user.type(dialog().getByRole('textbox', { name: '내리는 사유' }), '허위 정보입니다.');
    await user.click(dialog().getByRole('button', { name: '내리기' }));

    expect(await screen.findByText('구직 글을 내렸어요.')).toBeVisible();
    expect(sent).toEqual([
      expect.objectContaining({
        url: '/api/admin/seeker-posts/301/hide',
        body: { reason: '허위 정보입니다.' },
      }),
    ]);
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
  });

  it('[SEK-05] Given 서버 409 INVALID_STATE, When 내리기, Then 모달 안에 서버 message가 보인다', async () => {
    const user = userEvent.setup();
    enter('/admin/seeker-posts', {
      hide: () =>
        json(409, {
          code: 'INVALID_STATE',
          message: '이미 내려간 구직 글이에요.',
          fieldErrors: [],
        }),
    });

    const row = within(await screen.findByRole('row', { name: /사과 따기 가능합니다/ }));
    await user.click(row.getByRole('button', { name: '내리기' }));
    await user.type(dialog().getByRole('textbox', { name: '내리는 사유' }), '허위 정보입니다.');
    await user.click(dialog().getByRole('button', { name: '내리기' }));

    expect(await dialog().findByText('이미 내려간 구직 글이에요.')).toBeVisible();
  });

  it.each([
    ['0건', () => json(200, page([])), '조건에 맞는 구직 글이 없어요.'],
    [
      '오류',
      () => json(500, { code: 'INTERNAL_ERROR', message: '', fieldErrors: [] }),
      '다시 시도',
    ],
  ])(
    '[SEK-05] Given 409 뒤 다시 조회가 %s, When 내리기, Then 모달과 서버 message가 그대로 보인다',
    async (_name, refetch, settled) => {
      const user = userEvent.setup();
      enter('/admin/seeker-posts?status=OPEN', {
        list: (call) => (call === 1 ? json(200, page([OPEN])) : refetch()),
        hide: () =>
          json(409, {
            code: 'INVALID_STATE',
            message: '이미 내려간 구직 글이에요.',
            fieldErrors: [],
          }),
      });

      const row = within(await screen.findByRole('row', { name: /사과 따기 가능합니다/ }));
      await user.click(row.getByRole('button', { name: '내리기' }));
      await user.type(dialog().getByRole('textbox', { name: '내리는 사유' }), '허위 정보입니다.');
      await user.click(dialog().getByRole('button', { name: '내리기' }));

      expect(await dialog().findByText('이미 내려간 구직 글이에요.')).toBeVisible();
      await screen.findByText(settled, undefined, { timeout: 3000 });
      expect(dialog().getByText('이미 내려간 구직 글이에요.')).toBeVisible();
    },
  );

  it('[SEK-05] Given 409 INVALID_STATE, When 내리기, Then 성공과 같은 ["admin","seekerPosts"], ["seekerPosts"]를 무효화한다', async () => {
    const user = userEvent.setup();
    const { client } = enter('/admin/seeker-posts', {
      hide: () =>
        json(409, {
          code: 'INVALID_STATE',
          message: '이미 내려간 구직 글이에요.',
          fieldErrors: [],
        }),
    });
    const invalidate = vi.spyOn(client, 'invalidateQueries');

    const row = within(await screen.findByRole('row', { name: /사과 따기 가능합니다/ }));
    await user.click(row.getByRole('button', { name: '내리기' }));
    await user.type(dialog().getByRole('textbox', { name: '내리는 사유' }), '허위 정보입니다.');
    await user.click(dialog().getByRole('button', { name: '내리기' }));

    await dialog().findByText('이미 내려간 구직 글이에요.');
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'seekerPosts'] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['seekerPosts'] });
  });

  it('[SEK-05] Given 필터 변경, When status·keyword를 바꿈, Then URL 키와 요청 파라미터가 바뀐다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/admin/seeker-posts');
    await screen.findByRole('link', { name: '사과 따기 가능합니다' });
    expect(listRequests(fetchMock)[0]?.has('status')).toBe(false);

    await user.type(screen.getByRole('textbox', { name: '검색어' }), '사과');
    await user.selectOptions(screen.getByRole('combobox', { name: '상태' }), 'OPEN');
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() =>
      expect(currentLocation()).toBe('/admin/seeker-posts?keyword=%EC%82%AC%EA%B3%BC&status=OPEN'),
    );
    await waitFor(() => {
      const last = listRequests(fetchMock).at(-1);
      expect(last?.get('keyword')).toBe('사과');
      expect(last?.get('status')).toBe('OPEN');
    });
  });
});
