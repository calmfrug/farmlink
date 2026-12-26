import { screen, waitFor, within } from '@testing-library/react';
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
import type { components } from '../../api/schema';
import { jobSummaryOf } from '../../testing/fixtures';

const OPEN = {
  ...jobSummaryOf(),
  id: 101,
  title: '사과 수확 일손 구합니다',
  status: 'OPEN',
  posterName: '김농부',
  firstWorkDate: '2026-12-20',
  createdAt: '2026-12-10T09:30:00+09:00',
} satisfies components['schemas']['JobSummary'];

const HIDDEN = {
  ...OPEN,
  id: 102,
  title: '배 포장 도우미',
  status: 'HIDDEN',
  posterName: '이농부',
} satisfies components['schemas']['JobSummary'];

function page<T>(content: readonly T[]) {
  return { content: [...content], page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function listApi(
  content: readonly components['schemas']['JobSummary'][] = [OPEN, HIDDEN],
): ApiHandler {
  return ({ method, url }) =>
    method === 'GET' && hasQuery(url, '/api/admin/jobs')
      ? Promise.resolve(json(200, page(content)))
      : undefined;
}

function enter(path: string, content?: readonly components['schemas']['JobSummary'][]) {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle: listApi(content) });
}

function listRequest(fetchMock: Parameters<typeof requestsOf>[0]): URLSearchParams {
  const request = requestsOf(fetchMock)
    .filter((line) => line.startsWith('GET /api/admin/jobs?'))
    .at(-1);
  return new URLSearchParams(request?.split('?')[1] ?? '');
}

describe('관리자 공고 목록', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-04] Given URL에 status 없음, When 렌더, Then 상태 필터가 전체이고 status를 보내지 않는다', async () => {
    const { fetchMock } = enter('/admin/jobs');
    await screen.findByText('사과 수확 일손 구합니다');

    expect(listRequest(fetchMock).has('status')).toBe(false);
    expect(screen.getByRole('button', { name: '전체' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('[JOB-04] Given 관리자 공고 목록, When 열기, Then 상태 선택지에 "내림"이 있고 "승인 대기"와 "반려"는 없다', async () => {
    enter('/admin/jobs');
    await screen.findByText('사과 수확 일손 구합니다');

    const options = within(screen.getByRole('group', { name: '상태' })).getAllByRole('button');
    expect(options.map((option) => option.textContent)).toEqual([
      '전체',
      '모집중',
      '마감',
      '완료',
      '취소',
      '내림',
    ]);
  });

  it('[JOB-04] Given URL status=ALL, When 렌더, Then status를 보내지 않는다', async () => {
    const { fetchMock } = enter('/admin/jobs?status=ALL');
    await screen.findByText('사과 수확 일손 구합니다');

    expect(listRequest(fetchMock).has('status')).toBe(false);
  });

  it('[JOB-04] Given URL keyword=사과&page=2, When 렌더, Then keyword=사과, page=1을 보낸다', async () => {
    const { fetchMock } = enter('/admin/jobs?keyword=사과&page=2');
    await screen.findByText('사과 수확 일손 구합니다');

    const params = listRequest(fetchMock);
    expect(params.get('keyword')).toBe('사과');
    expect(params.get('page')).toBe('1');
  });

  it('[JOB-04] Given JobSummary 목록, When 렌더, Then 행에 title 링크, status 배지, posterName, firstWorkDate, createdAt이 보이고 버튼이 없다', async () => {
    enter('/admin/jobs?status=ALL');
    const link = await screen.findByRole('link', { name: '사과 수확 일손 구합니다' });

    expect(link).toHaveAttribute('href', '/admin/jobs/101');
    const row = within(screen.getByRole('row', { name: /사과 수확 일손 구합니다/ }));
    expect(row.getByText('모집중')).toBeVisible();
    expect(row.getByText('김농부')).toBeVisible();
    expect(row.getByText('2026-12-20')).toBeVisible();
    expect(row.getByText('2026-12-10')).toBeVisible();
    expect(within(screen.getByRole('table')).queryByRole('button')).toBeNull();
    expect(screen.getByRole('link', { name: '배 포장 도우미' })).toHaveAttribute(
      'href',
      '/admin/jobs/102',
    );
  });

  it('[JOB-04] Given 0건, When 렌더, Then "조건에 맞는 공고가 없어요."다', async () => {
    enter('/admin/jobs', []);

    expect(await screen.findByText('조건에 맞는 공고가 없어요.')).toBeVisible();
  });

  it('[RPT-09] Given 관리자 공고 목록, When "신고로 가려진 공고만"을 켬, Then URL에 blinded=true가 쓰이고 page가 1이며 요청에 blinded=true가 간다. 끄면 키가 없다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/admin/jobs?page=3');
    await screen.findByText('사과 수확 일손 구합니다');

    await user.click(screen.getByRole('checkbox', { name: '신고로 가려진 공고만' }));

    await waitFor(() => expect(listRequest(fetchMock).get('blinded')).toBe('true'));
    expect(currentLocation()).toBe('/admin/jobs?blinded=true');
    expect(listRequest(fetchMock).get('page')).toBe('0');

    await user.click(screen.getByRole('checkbox', { name: '신고로 가려진 공고만' }));

    await waitFor(() => expect(currentLocation()).toBe('/admin/jobs'));
    expect(listRequest(fetchMock).has('blinded')).toBe(false);
  });

  it('[RPT-09] Given 검색어를 치고 [검색]을 누르지 않음, When 체크박스를 켬, Then 검색어도 함께 조건이 된다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/admin/jobs');
    await screen.findByText('사과 수확 일손 구합니다');

    await user.type(screen.getByRole('textbox', { name: '검색어' }), '사과');
    await user.click(screen.getByRole('checkbox', { name: '신고로 가려진 공고만' }));

    await waitFor(() => expect(listRequest(fetchMock).get('blinded')).toBe('true'));
    expect(listRequest(fetchMock).get('keyword')).toBe('사과');
    expect(screen.getByRole('textbox', { name: '검색어' })).toHaveValue('사과');
  });

  it('[RPT-09] Given blindedAt이 있는 공고 행, When 렌더, Then status 배지 옆에 "검토 중" 배지가 보인다', async () => {
    enter('/admin/jobs', [{ ...OPEN, blindedAt: '2026-12-11T09:30:00+09:00' }, HIDDEN]);
    const blinded = within(await screen.findByRole('row', { name: /사과 수확 일손 구합니다/ }));

    expect(blinded.getByText('모집중')).toBeVisible();
    expect(blinded.getByText('검토 중')).toBeVisible();
  });
});

describe('관리자 공고 목록 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-04] Given 받은 공고 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter('/admin/jobs');
    await screen.findByText('사과 수확 일손 구합니다');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByText('사과 수확 일손 구합니다')).toBeVisible();
  });
});
