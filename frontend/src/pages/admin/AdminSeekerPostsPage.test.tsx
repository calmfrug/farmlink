import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { choose } from './selector';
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

const SEEKER = {
  id: 7,
  name: '박구직',
  gradeCode: 'NORMAL',
  completedCount: 0,
  noShowCount90d: 0,
} satisfies components['schemas']['SeekerSummary'];

const OPEN = {
  id: 301,
  title: '사과 따기 가능합니다',
  status: 'OPEN',
  seeker: SEEKER,
  regionCode: '47',
  regionName: '경북',
  desiredWage: 120000,
  desiredWageType: 'DAILY',
  inProgress: false,
  firstAvailableDate: '2026-12-20',
  lastAvailableDate: '2026-12-24',
  availableDayCount: 5,
  createdAt: '2026-12-10T09:30:00+09:00',
} satisfies components['schemas']['SeekerPostSummary'];
const DETAIL = {
  ...OPEN,
  availableDates: ['2026-12-20', '2026-12-24'],
  mine: false,
  offerable: false,
} satisfies components['schemas']['SeekerPostDetail'];
const CLOSED = {
  ...OPEN,
  id: 302,
  title: '배 포장 가능',
  status: 'CLOSED',
} satisfies components['schemas']['SeekerPostSummary'];
const HIDDEN = {
  ...OPEN,
  id: 303,
  title: '내려간 글',
  status: 'HIDDEN',
} satisfies components['schemas']['SeekerPostSummary'];

const REQUIRED = '필수 항목입니다. 값을 입력하거나 고르세요.';

type Sent = { method: string; url: string; body: unknown };

function page<T>(content: readonly T[]) {
  return { content: [...content], page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function api({
  content = [OPEN, CLOSED, HIDDEN],
  hide = () => json(200, { ...DETAIL, status: 'HIDDEN' }),
  unblind = () => json(200, DETAIL),
  sent = [],
  list,
}: {
  content?: readonly components['schemas']['SeekerPostSummary'][];
  hide?: () => Response;
  unblind?: () => Response;
  sent?: Sent[];
  list?: (call: number) => Response;
} = {}): ApiHandler {
  let calls = 0;
  return (request) => {
    if (request.method === 'GET' && hasQuery(request.url, '/api/admin/seeker-posts')) {
      calls += 1;
      return Promise.resolve(list === undefined ? json(200, page(content)) : list(calls));
    }
    if (request.method === 'POST' && request.url === '/api/admin/seeker-posts/301/hide') {
      sent.push(request);
      return Promise.resolve(hide());
    }
    if (request.method === 'POST' && request.url === '/api/admin/seeker-posts/301/unblind') {
      sent.push(request);
      return Promise.resolve(unblind());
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

function alert() {
  return within(screen.getByRole('alertdialog'));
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

  it('[SEK-05] Given 마지막 쪽의 행이 모두 빠짐, When 진입, Then 머리글만 있는 표 대신 쪽 이동만 보인다', async () => {
    enter('/admin/seeker-posts?page=2', {
      list: () => json(200, { ...page([]), totalElements: 20, totalPages: 1 }),
    });

    expect(await screen.findByRole('navigation', { name: '페이지' })).toBeVisible();
    expect(screen.queryByRole('table')).toBeNull();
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

    expect(await screen.findByText('구직 글을 내렸어요')).toBeVisible();
    expect(sent).toEqual([
      expect.objectContaining({
        url: '/api/admin/seeker-posts/301/hide',
        body: { reason: '허위 정보입니다.' },
      }),
    ]);
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
  });

  it('[SEK-05] Given 서버 409 INVALID_STATE, When 내리기, Then 모달이 닫히고 3절 표준 토스트가 뜨며 서버 message는 보이지 않는다', async () => {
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

    expect(
      await screen.findByText('현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.'),
    ).toBeVisible();
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    expect(screen.queryByText('이미 내려간 구직 글이에요.')).toBeNull();
  });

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

    await screen.findByText('현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.');
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'seekerPosts'] });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['seekerPosts'] });
  });

  it('[SEK-05] Given 필터 변경, When status·keyword를 바꿈, Then URL 키와 요청 파라미터가 바뀐다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/admin/seeker-posts');
    await screen.findByRole('link', { name: '사과 따기 가능합니다' });
    expect(listRequests(fetchMock)[0]?.has('status')).toBe(false);

    await user.type(screen.getByRole('textbox', { name: '검색어' }), '사과');
    await choose(user, screen.getByRole('combobox', { name: '상태' }), '게시중');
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

  it('[RPT-09] Given 관리자 구직 글 목록의 가려진 행, When 렌더, Then 관리 열에 [내리기]와 [다시 보이기]가 함께 보이고 "검토 중" 배지가 보인다', async () => {
    enter('/admin/seeker-posts', {
      content: [{ ...OPEN, blindedAt: '2026-12-11T09:30:00+09:00' }, CLOSED],
    });
    const blinded = within(await screen.findByRole('row', { name: /사과 따기 가능합니다/ }));
    const plain = within(screen.getByRole('row', { name: /배 포장 가능/ }));

    expect(blinded.getByText('검토 중')).toBeVisible();
    expect(blinded.getByRole('button', { name: '내리기' })).toBeVisible();
    expect(blinded.getByRole('button', { name: '다시 보이기' })).toBeVisible();
    expect(plain.queryByRole('button', { name: '다시 보이기' })).toBeNull();
  });

  it('[RPT-09] Given 관리자 구직 글 목록, When "신고로 가려진 구직 글만"을 켬, Then URL에 blinded=true가 쓰이고 page가 1이며 요청에 blinded=true가 간다. 끄면 키가 없다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/admin/seeker-posts?page=3');
    await screen.findByRole('link', { name: '사과 따기 가능합니다' });

    await user.click(screen.getByRole('checkbox', { name: '신고로 가려진 구직 글만' }));

    await waitFor(() => expect(listRequests(fetchMock).at(-1)?.get('blinded')).toBe('true'));
    expect(currentLocation()).toBe('/admin/seeker-posts?blinded=true');
    expect(listRequests(fetchMock).at(-1)?.get('page')).toBe('0');

    await user.click(screen.getByRole('checkbox', { name: '신고로 가려진 구직 글만' }));

    await waitFor(() => expect(currentLocation()).toBe('/admin/seeker-posts'));
    expect(listRequests(fetchMock).at(-1)?.has('blinded')).toBe(false);
  });

  it('[RPT-09] Given 검색어와 상태를 바꾸고 [검색]을 누르지 않음, When 체크박스를 켬, Then 검색어와 상태도 함께 조건이 된다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/admin/seeker-posts');
    await screen.findByRole('link', { name: '사과 따기 가능합니다' });

    await user.type(screen.getByRole('textbox', { name: '검색어' }), '사과');
    await choose(user, screen.getByRole('combobox', { name: '상태' }), '게시중');
    await user.click(screen.getByRole('checkbox', { name: '신고로 가려진 구직 글만' }));

    await waitFor(() => expect(listRequests(fetchMock).at(-1)?.get('blinded')).toBe('true'));
    expect(listRequests(fetchMock).at(-1)?.get('keyword')).toBe('사과');
    expect(listRequests(fetchMock).at(-1)?.get('status')).toBe('OPEN');
    expect(screen.getByRole('textbox', { name: '검색어' })).toHaveValue('사과');
  });

  it('[RPT-09] Given 가려진 행의 [다시 보이기], When 모달에서 확인, Then POST unblind 뒤 토스트 "다시 보이게 했어요"와 목록 재조회다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { fetchMock } = enter('/admin/seeker-posts', {
      content: [{ ...OPEN, blindedAt: '2026-12-11T09:30:00+09:00' }],
      sent,
    });

    await user.click(await screen.findByRole('button', { name: '다시 보이기' }));
    expect(alert().getByText('글을 다시 보이게 할까요?')).toBeVisible();
    await user.click(alert().getByRole('button', { name: '다시 보이기' }));

    expect(await screen.findByText('다시 보이게 했어요')).toBeVisible();
    expect(sent).toEqual([
      expect.objectContaining({ method: 'POST', url: '/api/admin/seeker-posts/301/unblind' }),
    ]);
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
  });

  it('[RPT-09] Given 다시 보이기가 409 INVALID_STATE, When 확인, Then 모달이 닫히고 표준 토스트 뒤 목록을 다시 조회한다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/admin/seeker-posts', {
      content: [{ ...OPEN, blindedAt: '2026-12-11T09:30:00+09:00' }],
      unblind: () => json(409, { code: 'INVALID_STATE', message: '', fieldErrors: [] }),
    });

    await user.click(await screen.findByRole('button', { name: '다시 보이기' }));
    await user.click(alert().getByRole('button', { name: '다시 보이기' }));

    expect(
      await screen.findByText('현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.'),
    ).toBeVisible();
    expect(screen.queryByRole('alertdialog')).toBeNull();
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
  });
});

describe('관리자 구직 글 목록 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-05] Given 받은 구직 글 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter('/admin/seeker-posts');
    await screen.findByRole('link', { name: '사과 따기 가능합니다' });

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByRole('link', { name: '사과 따기 가능합니다' })).toBeVisible();
  });
});
