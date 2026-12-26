import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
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

const ACTIVE = {
  id: 7,
  memberA: { id: 5, name: '이영희' },
  memberB: { id: 9, name: '최민수' },
  reportId: 31,
  reason: '노쇼 신고 승인',
  blockedBy: { id: 1, name: '관리자' },
  createdAt: '2026-12-05T10:00:00+09:00',
  active: true,
  releasedAt: null,
  releasedBy: null,
  releaseReason: null,
} satisfies components['schemas']['BlockItem'];

const RELEASED = {
  id: 8,
  memberA: { id: 2, name: '김농부' },
  memberB: { id: 3, name: '박일꾼' },
  reportId: null,
  reason: '관리자 직접 차단',
  blockedBy: { id: 1, name: '관리자' },
  createdAt: '2026-11-20T09:00:00+09:00',
  active: false,
  releasedAt: '2026-12-01T15:30:00+09:00',
  releasedBy: { id: 1, name: '운영자' },
  releaseReason: '오해가 풀렸습니다.',
} satisfies components['schemas']['BlockItem'];

type Sent = { method: string; url: string; body: unknown };

function page<T>(content: readonly T[]) {
  return { content: [...content], page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function failure(status: number, code: ErrorCode, fieldErrors: readonly FieldError[] = []) {
  return () => json(status, { code, message: '', fieldErrors });
}

function blocksApi({
  content = [ACTIVE, RELEASED],
  release = () => json(200, { ...ACTIVE, active: false }),
  sent = [],
}: {
  content?: readonly components['schemas']['BlockItem'][];
  release?: () => Response;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && hasQuery(url, '/api/admin/blocks')) {
      return Promise.resolve(json(200, page(content)));
    }
    if (method === 'POST' && url === '/api/admin/blocks/7/release') {
      sent.push(request);
      return Promise.resolve(release());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler = blocksApi(), path = '/admin/blocks') {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle });
}

function listRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) => line.startsWith('GET /api/admin/blocks?'));
}

function paramsOf(line: string | undefined): URLSearchParams {
  return new URLSearchParams(line?.split('?')[1] ?? '');
}

describe('관리자 차단 목록', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-07] Given BlockItem 목록, When 렌더, Then 행에 memberA.name, memberB.name, reason, reportId, blockedBy.name, createdAt, active, releasedAt, releasedBy.name, releaseReason이 보인다', async () => {
    enter();
    await screen.findByText('노쇼 신고 승인');

    const active = within(screen.getByRole('row', { name: /노쇼 신고 승인/ }));
    expect(active.getByText('이영희')).toBeVisible();
    expect(active.getByText('최민수')).toBeVisible();
    expect(active.getByText('관리자')).toBeVisible();
    expect(active.getByText('2026-12-05')).toBeVisible();
    expect(active.getByText('차단 중')).toBeVisible();

    const released = within(screen.getByRole('row', { name: /관리자 직접 차단/ }));
    expect(released.getByText('김농부')).toBeVisible();
    expect(released.getByText('박일꾼')).toBeVisible();
    expect(released.getByText('해제됨')).toBeVisible();
    expect(released.getByText('2026-12-01')).toBeVisible();
    expect(released.getByText('운영자')).toBeVisible();
    expect(released.getByText('오해가 풀렸습니다.')).toBeVisible();
  });

  it('[RPT-07] Given reportId 있음과 없음, When 렌더, Then 있으면 /admin/reports/:id 링크이고 없으면 링크가 없다', async () => {
    enter();
    await screen.findByText('노쇼 신고 승인');

    const withReport = within(screen.getByRole('row', { name: /노쇼 신고 승인/ }));
    expect(withReport.getByRole('link', { name: '31' })).toHaveAttribute(
      'href',
      '/admin/reports/31',
    );
    const withoutReport = within(screen.getByRole('row', { name: /관리자 직접 차단/ }));
    expect(withoutReport.queryByRole('link')).toBeNull();
  });

  it('[RPT-07] Given 차단 중인 행의 releasedAt, releasedBy, releaseReason이 null, When 렌더, Then 해제일, 해제자, 해제 사유 칸이 모두 "-"다', async () => {
    enter();
    await screen.findByText('노쇼 신고 승인');

    const cells = within(screen.getByRole('row', { name: /노쇼 신고 승인/ })).getAllByRole('cell');
    expect(cells.slice(8, 11).map((cell) => cell.textContent)).toEqual(['-', '-', '-']);
    expect(within(cells[7]).getByRole('button', { name: '해제' })).toBeVisible();
    expect(screen.queryByText('1970-01-01')).toBeNull();
  });

  it('[RPT-07] Given active true와 false, When 렌더, Then true만 [해제]가 보인다', async () => {
    enter();
    await screen.findByText('노쇼 신고 승인');

    expect(
      within(screen.getByRole('row', { name: /노쇼 신고 승인/ })).getByRole('button', {
        name: '해제',
      }),
    ).toBeVisible();
    expect(
      within(screen.getByRole('row', { name: /관리자 직접 차단/ })).queryByRole('button'),
    ).toBeNull();
  });

  it('[RPT-07] Given URL memberId=5&active=true&page=2, When 렌더, Then 같은 키와 page=1로 조회한다', async () => {
    const { fetchMock } = enter(blocksApi(), '/admin/blocks?memberId=5&active=true&page=2');
    await screen.findByText('노쇼 신고 승인');

    const params = paramsOf(listRequests(fetchMock)[0]);
    expect(params.get('memberId')).toBe('5');
    expect(params.get('active')).toBe('true');
    expect(params.get('page')).toBe('1');
  });

  it.each(['abc', '12a'])(
    '[RPT-07] Given 회원 번호 %s, When [검색], Then 요청하지 않고 입력 아래에 "0 이상의 숫자만 입력하세요."를 보이며 입력을 비우지 않는다',
    async (value) => {
      const user = userEvent.setup();
      const { fetchMock } = enter();
      await screen.findByText('노쇼 신고 승인');
      const before = listRequests(fetchMock).length;

      await user.type(screen.getByLabelText('회원 번호'), value);
      await user.click(screen.getByRole('button', { name: '검색' }));

      expect(await screen.findByText('0 이상의 숫자만 입력하세요.')).toBeVisible();
      expect(screen.getByLabelText('회원 번호')).toHaveValue(value);
      expect(listRequests(fetchMock)).toHaveLength(before);
    },
  );

  it('[RPT-07] Given 마지막 쪽의 행이 모두 빠짐, When 렌더, Then 머리글만 있는 표 대신 쪽 이동만 보인다', async () => {
    enter(
      ({ method, url }) =>
        method === 'GET' && hasQuery(url, '/api/admin/blocks')
          ? Promise.resolve(json(200, { ...page([]), totalElements: 20, totalPages: 1 }))
          : undefined,
      '/admin/blocks?page=2',
    );

    expect(await screen.findByRole('navigation', { name: '페이지' })).toBeVisible();
    expect(screen.queryByRole('table')).toBeNull();
  });

  it('[RPT-07] Given 0건, When 렌더, Then "조건에 맞는 차단이 없어요."다', async () => {
    enter(blocksApi({ content: [] }));

    expect(await screen.findByText('조건에 맞는 차단이 없어요.')).toBeVisible();
  });
});

describe('관리자 차단 해제', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function openRelease(user: ReturnType<typeof userEvent.setup>) {
    await screen.findByText('노쇼 신고 승인');
    await user.click(
      within(screen.getByRole('row', { name: /노쇼 신고 승인/ })).getByRole('button', {
        name: '해제',
      }),
    );
    return within(screen.getByRole('dialog'));
  }

  it('[RPT-07] Given [해제] 모달, When 렌더, Then 확인 버튼이 danger 색이 아니다', async () => {
    const user = userEvent.setup();
    enter(blocksApi());
    const modal = await openRelease(user);

    expect(modal.getByRole('button', { name: '해제' })).not.toHaveAttribute(
      'data-variant',
      'destructive',
    );
  });

  it('[RPT-07] Given [해제], When 사유 없이 확인, Then 요청하지 않는다. 사유를 넣으면 POST release 본문에 reason이 있다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(blocksApi({ sent }));
    const modal = await openRelease(user);

    await user.click(modal.getByRole('button', { name: '해제' }));
    expect(await modal.findByText('필수 항목입니다. 값을 입력하거나 고르세요.')).toBeVisible();
    expect(sent).toHaveLength(0);

    await user.type(modal.getByLabelText('해제 사유'), '오해가 풀렸습니다.');
    await user.click(modal.getByRole('button', { name: '해제' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({ reason: '오해가 풀렸습니다.' });
  });

  it('[RPT-07] Given 모든 요청이 네트워크 오류, When 사유를 넣고 확인, Then 목록이 [다시 시도]로 바뀌어도 모달과 입력한 사유가 그대로다', async () => {
    const user = userEvent.setup();
    let offline = false;
    const online = blocksApi();
    enter((request) =>
      offline && request.url !== '/api/members/me'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : online(request),
    );
    const modal = await openRelease(user);

    await user.type(modal.getByLabelText('해제 사유'), '오해가 풀렸습니다.');
    offline = true;
    await user.click(modal.getByRole('button', { name: '해제' }));

    expect(
      await screen.findByRole('button', { name: '다시 시도' }, { timeout: 4000 }),
    ).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
    expect(screen.getByLabelText('해제 사유')).toHaveValue('오해가 풀렸습니다.');
  });

  it("[RPT-07] Given 해제 성공, When 확인, Then 토스트 뒤 ['admin', 'blocks']가 무효화된다", async () => {
    const user = userEvent.setup();
    const { client, fetchMock } = enter();
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const modal = await openRelease(user);

    await user.type(modal.getByLabelText('해제 사유'), '오해가 풀렸습니다.');
    await user.click(modal.getByRole('button', { name: '해제' }));

    expect(await screen.findByText('해제했어요')).toBeVisible();
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'blocks'] });
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    expect(queryAnyDialog()).toBeNull();
  });

  it('[RPT-07] Given 해제가 409 INVALID_STATE, When 확인, Then 3절 토스트 뒤 목록 새로고침이다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(blocksApi({ release: failure(409, 'INVALID_STATE') }));
    const modal = await openRelease(user);

    await user.type(modal.getByLabelText('해제 사유'), '오해가 풀렸습니다.');
    await user.click(modal.getByRole('button', { name: '해제' }));

    expect(
      await screen.findByText('현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.'),
    ).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
  });
});

describe('관리자 차단 목록 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-07] Given 받은 차단 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter();
    await screen.findByText('노쇼 신고 승인');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByText('노쇼 신고 승인')).toBeVisible();
  });
});
