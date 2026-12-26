import { screen, within, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { choose } from './selector';
import { hasQuery, json, renderAt, requestsOf, type ApiHandler } from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';

const RECEIVED = {
  id: 12,
  scheduleId: 3,
  applicationId: 8,
  workDate: '2026-12-11',
  job: { id: 101, title: '사과 수확 일손 구합니다' },
  poster: { id: 5, name: '이영희' },
  worker: { id: 9, name: '최민수' },
  status: 'RECEIVED',
  createdAt: '2026-12-11T11:00:00+09:00',
  processedAt: null,
} satisfies components['schemas']['AttendanceDisputeItem'];

const ACCEPTED = {
  ...RECEIVED,
  id: 11,
  job: { id: 102, title: '배 포장 도우미' },
  status: 'ACCEPTED',
  createdAt: '2026-12-10T09:00:00+09:00',
  processedAt: '2026-12-10T12:00:00+09:00',
} satisfies components['schemas']['AttendanceDisputeItem'];

function page<T>(content: readonly T[]) {
  return { content: [...content], page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function disputesApi(
  content: readonly components['schemas']['AttendanceDisputeItem'][] = [RECEIVED, ACCEPTED],
): ApiHandler {
  return ({ method, url }) => {
    if (method === 'GET' && hasQuery(url, '/api/admin/attendance-disputes')) {
      return Promise.resolve(json(200, page(content)));
    }
    return undefined;
  };
}

function enter(
  path = '/admin/disputes',
  content?: readonly components['schemas']['AttendanceDisputeItem'][],
) {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle: disputesApi(content) });
}

function listRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) =>
    line.startsWith('GET /api/admin/attendance-disputes?'),
  );
}

function paramsOf(line: string | undefined): URLSearchParams {
  return new URLSearchParams(line?.split('?')[1] ?? '');
}

describe('관리자 출근 이의 목록', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-04] Given URL에 status가 없음, When 목록 렌더, Then status=RECEIVED를 보낸다. "전체"를 고르면 status 없이 보낸다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter();
    await screen.findByRole('link', { name: '12' });

    expect(Object.fromEntries(paramsOf(listRequests(fetchMock)[0]))).toEqual({
      status: 'RECEIVED',
      page: '0',
    });

    await choose(user, screen.getByRole('combobox', { name: '상태' }), '전체');
    await user.click(screen.getByRole('button', { name: '검색' }));

    await vi.waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    expect(Object.fromEntries(paramsOf(listRequests(fetchMock)[1]))).toEqual({ page: '0' });
  });

  it('[APP-04] Given AttendanceDisputeItem 목록, When 렌더, Then 행에 id 링크, job.title, workDate, worker.name, poster.name, status 배지, createdAt이 보인다', async () => {
    enter();
    const link = await screen.findByRole('link', { name: '12' });

    expect(link).toHaveAttribute('href', '/admin/disputes/12');
    const row = within(screen.getByRole('row', { name: /사과 수확 일손 구합니다/ }));
    expect(row.getByText('2026-12-11')).toBeVisible();
    expect(row.getByText('최민수')).toBeVisible();
    expect(row.getByText('이영희')).toBeVisible();
    expect(row.getByText('접수')).toBeVisible();
    expect(row.getByText('2026-12-11 11:00')).toBeVisible();
    const other = within(screen.getByRole('row', { name: /배 포장 도우미/ }));
    expect(other.getByText('인정')).toBeVisible();
    expect(other.getByRole('link', { name: '11' })).toHaveAttribute('href', '/admin/disputes/11');
  });

  it('[APP-04] Given 0건, When 렌더, Then "조건에 맞는 이의가 없어요."다', async () => {
    enter('/admin/disputes', []);

    expect(await screen.findByText('조건에 맞는 이의가 없어요.')).toBeVisible();
  });

  it('[APP-04] Given URL page=2, When 렌더, Then page=1을 보낸다', async () => {
    const { fetchMock } = enter('/admin/disputes?status=ACCEPTED&page=2');
    await screen.findByRole('link', { name: '12' });

    expect(Object.fromEntries(paramsOf(listRequests(fetchMock)[0]))).toEqual({
      status: 'ACCEPTED',
      page: '1',
    });
  });
});

describe('관리자 출근 이의 목록 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-04] Given 받은 이의 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter();
    await screen.findByRole('link', { name: '12' });

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByRole('link', { name: '12' })).toBeVisible();
  });
});
