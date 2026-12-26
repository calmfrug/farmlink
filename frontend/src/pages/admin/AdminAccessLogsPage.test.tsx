import { cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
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
import { choose } from './selector';
import type { components } from '../../api/schema';

const LOGS = [
  {
    id: 3,
    adminId: 1,
    adminName: '운영자',
    action: 'MEMBER_VIEW',
    targetMemberId: 12,
    summary: null,
    createdAt: '2026-12-10T15:00:00+09:00',
  },
  {
    id: 2,
    adminId: 2,
    adminName: '관리자',
    action: 'MEMBER_EXCEL',
    targetMemberId: null,
    summary: '조건 없음, 4행',
    createdAt: '2026-12-09T10:30:00+09:00',
  },
  {
    id: 1,
    adminId: 1,
    adminName: '운영자',
    action: 'SETTLEMENT_EXCEL',
    targetMemberId: null,
    summary: '기간 2026-12-01~2026-12-02, 2행',
    createdAt: '2026-12-08T09:20:00+09:00',
  },
] satisfies components['schemas']['AccessLogItem'][];

function page<T>(content: readonly T[]) {
  return { content: [...content], page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function accessLogsApi(
  content: readonly components['schemas']['AccessLogItem'][] = LOGS,
): ApiHandler {
  return (request) => {
    if (request.method === 'GET' && hasQuery(request.url, '/api/admin/access-logs')) {
      return Promise.resolve(json(200, page(content)));
    }
    return undefined;
  };
}

function enter(handle: ApiHandler = accessLogsApi(), path = '/admin/access-logs') {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle });
}

function listRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) => line.startsWith('GET /api/admin/access-logs?'));
}

function paramsOf(line: string | undefined): URLSearchParams {
  return new URLSearchParams(line?.split('?')[1] ?? '');
}

describe('관리자 접근 기록', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[PRV-05] Given 관리자 로그인과 접근 기록 3건, When /admin/access-logs 렌더, Then 최신순 3행에 일시, 관리자 이름, 행위 라벨("회원 상세 열람"), 대상 회원 링크, 내용이 보인다. 대상이 없는 행은 "-"다', async () => {
    enter();
    await screen.findByText('조건 없음, 4행');

    expect(screen.getByRole('heading', { name: '접근 기록' })).toBeVisible();
    expect(
      screen.getByText(
        '관리자가 개인정보를 열어 보거나 내려받은 기록이에요. 지우거나 고칠 수 없어요.',
      ),
    ).toBeVisible();

    const rows = screen.getAllByRole('row').slice(1);
    expect(rows).toHaveLength(3);

    const latest = within(rows[0]);
    expect(latest.getByText('2026-12-10 15:00')).toBeVisible();
    expect(latest.getByText('운영자')).toBeVisible();
    expect(latest.getByText('회원 상세 열람')).toBeVisible();
    expect(latest.getByRole('link', { name: '12' })).toHaveAttribute('href', '/admin/members/12');
    expect(latest.getByRole('cell', { name: '-' })).toBeVisible();

    const middle = within(rows[1]);
    expect(middle.getByText('2026-12-09 10:30')).toBeVisible();
    expect(middle.getByText('관리자')).toBeVisible();
    expect(middle.getByText('회원 엑셀')).toBeVisible();
    expect(middle.queryByRole('link')).toBeNull();
    expect(middle.getAllByRole('cell')[3]).toHaveTextContent(/^-$/);
    expect(middle.getByText('조건 없음, 4행')).toBeVisible();

    const oldest = within(rows[2]);
    expect(oldest.getByText('2026-12-08 09:20')).toBeVisible();
    expect(oldest.getByText('정산 엑셀')).toBeVisible();
    expect(oldest.getByText('기간 2026-12-01~2026-12-02, 2행')).toBeVisible();
  });

  it('[PRV-05] Given 접근 기록 0건, When 렌더, Then "접근 기록이 없어요."가 보인다. 행위 필터를 건 뒤 0건이면 "조건에 맞는 기록이 없어요."가 보인다', async () => {
    enter(accessLogsApi([]));
    expect(await screen.findByText('접근 기록이 없어요.')).toBeVisible();

    cleanup();
    vi.unstubAllGlobals();
    enter(accessLogsApi([]), '/admin/access-logs?action=MEMBER_VIEW');

    expect(await screen.findByText('조건에 맞는 기록이 없어요.')).toBeVisible();
    expect(screen.queryByText('접근 기록이 없어요.')).not.toBeInTheDocument();
  });

  it('[PRV-05] Given 행위 필터에서 "정산 엑셀"을 고르고 [검색], When 요청, Then action=SETTLEMENT_EXCEL이 쿼리에 있고 URL에 같은 키가 남으며 새로고침해도 같은 조건이다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter();
    await screen.findByText('조건 없음, 4행');

    await choose(user, screen.getByRole('combobox', { name: '행위' }), '정산 엑셀');
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    const searched = paramsOf(listRequests(fetchMock)[1]);
    expect(searched.get('action')).toBe('SETTLEMENT_EXCEL');
    expect(searched.get('page')).toBe('0');

    await waitFor(() =>
      expect(currentLocation()).toBe('/admin/access-logs?action=SETTLEMENT_EXCEL'),
    );
    const current = currentLocation() ?? '/admin/access-logs';
    cleanup();
    vi.unstubAllGlobals();
    const { fetchMock: reloadedFetch } = enter(accessLogsApi(), current);

    await waitFor(() => expect(listRequests(reloadedFetch)).toHaveLength(1));
    expect(screen.getByRole('combobox', { name: '행위' })).toHaveTextContent('정산 엑셀');
    expect(paramsOf(listRequests(reloadedFetch)[0]).get('action')).toBe('SETTLEMENT_EXCEL');
  });
});

describe('관리자 접근 기록 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[PRV-05] Given 받은 기록 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter();
    await screen.findByText('조건 없음, 4행');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByText('조건 없음, 4행')).toBeVisible();
  });
});
