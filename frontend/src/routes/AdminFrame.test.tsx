import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { components } from '../api/schema';
import { stubScreen } from '../testing/media';
import {
  currentLocation,
  hasQuery,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../testing/session';
import { AppRoutes } from './AppRoutes';

const OLDEST = '2026-12-05T09:00:00+09:00';

const COUNTS = {
  reports: { count: 3, oldestAt: OLDEST },
  disputes: { count: 2, oldestAt: OLDEST },
  passwordResets: { count: 1, oldestAt: OLDEST },
  blindedJobs: { count: 4, oldestAt: OLDEST },
  blindedSeekerPosts: { count: 0, oldestAt: null },
} satisfies components['schemas']['PendingCounts'];

const REPORT = {
  id: 31,
  status: 'RECEIVED',
  reasonType: 'R1',
  reasonName: '노쇼',
  content: '약속한 날 나오지 않았습니다.',
  createdAt: OLDEST,
  reporter: { id: 5, name: '이영희', gradeCode: 'GOOD', status: 'ACTIVE' },
  target: { id: 9, name: '최민수', gradeCode: 'NORMAL', status: 'ACTIVE' },
  dealings: [],
  pastReports: [],
} satisfies components['schemas']['ReportAdminDetail'];

function adminApi(): ApiHandler {
  let received = COUNTS.reports.count;
  return ({ method, url }) => {
    if (url === '/api/admin/pending-counts') {
      return Promise.resolve(
        json(200, { ...COUNTS, reports: { count: received, oldestAt: OLDEST } }),
      );
    }
    if (method === 'GET' && url === '/api/admin/reports/31') {
      return Promise.resolve(json(200, REPORT));
    }
    if (method === 'POST' && url === '/api/admin/reports/31/dismiss') {
      received -= 1;
      return Promise.resolve(json(200, { ...REPORT, status: 'DISMISSED' }));
    }
    if (hasQuery(url, '/api/admin/jobs') || hasQuery(url, '/api/admin/batch/executions')) {
      return Promise.resolve(
        json(200, { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }),
      );
    }
    return undefined;
  };
}

function enter(path: string, handle: ApiHandler = adminApi()) {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle });
}

async function menu() {
  return within(await screen.findByRole('navigation', { name: '관리자 메뉴' }));
}

describe('관리자 틀', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[ADM-02] Given 처리할 건수, When 관리자 메뉴 렌더, Then 1건 이상인 항목에만 건수가 붙는다', async () => {
    enter('/admin/jobs');
    const nav = await menu();

    expect(await nav.findByRole('link', { name: '신고, 처리할 일 3건' })).toHaveTextContent(
      '신고3',
    );
    expect(nav.getByRole('link', { name: '출근 이의, 처리할 일 2건' })).toBeVisible();
    expect(nav.getByRole('link', { name: '회원, 처리할 일 1건' })).toBeVisible();
    expect(nav.getByRole('link', { name: '공고, 처리할 일 4건' })).toBeVisible();
    expect(nav.getByRole('link', { name: '구직 글' })).toHaveTextContent(/^구직 글$/);
    expect(screen.getByRole('button', { name: '화면 이동' })).toBeVisible();
  });

  it('[RPT-04] Given 신고를 처리함, When 응답이 옴, Then 메뉴의 신고 건수를 다시 받는다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter('/admin/reports/31');
    expect(await (await menu()).findByRole('link', { name: '신고, 처리할 일 3건' })).toBeVisible();

    await user.type(await screen.findByLabelText('처리 사유'), '확인되지 않는 내용입니다.');
    await user.click(screen.getByRole('button', { name: '기각' }));

    expect(await (await menu()).findByRole('link', { name: '신고, 처리할 일 2건' })).toBeVisible();
    expect(
      requestsOf(fetchMock).filter((line) => line === 'GET /api/admin/pending-counts'),
    ).toHaveLength(2);
  });

  it('(ID 없음) Given 관리자 화면, When Ctrl+K를 누르고 "배치"를 고름, Then 배치 화면이 열린다. 입력 중인 글은 지워지지 않는다', async () => {
    const user = userEvent.setup();
    enter('/admin/jobs');
    const keyword = await screen.findByRole('textbox', { name: '검색어' });
    await user.type(keyword, '사과');

    await user.keyboard('{Control>}k{/Control}');
    const dialog = within(await screen.findByRole('dialog', { name: '화면 이동' }));
    expect(keyword).toHaveValue('사과');

    await user.type(dialog.getByRole('combobox', { name: '화면 이름' }), '배치');
    await user.click(await dialog.findByRole('option', { name: '배치' }));

    expect(await screen.findByRole('heading', { name: '배치', level: 1 })).toBeVisible();
    expect(currentLocation()).toBe('/admin/batch');
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  });

  it('(ID 없음) Given 확인 모달이 열려 있음, When Ctrl+K를 누름, Then 화면 이동 창이 열리지 않고 모달이 남는다', async () => {
    const user = userEvent.setup();
    enter('/admin/batch');
    await user.click(await screen.findByRole('button', { name: '실행' }));
    expect(await screen.findByRole('alertdialog', { name: '배치를 실행할까요?' })).toBeVisible();

    await user.keyboard('{Control>}k{/Control}');

    expect(screen.queryByRole('dialog', { name: '화면 이동' })).toBeNull();
    expect(screen.getByRole('alertdialog', { name: '배치를 실행할까요?' })).toBeVisible();
  });

  it('(ID 없음) Given 좁은 화면, When 메뉴를 열고 항목을 누름, Then 그 화면으로 가고 메뉴가 닫힌다. Esc로도 닫힌다', async () => {
    stubScreen(true);
    const user = userEvent.setup();
    enter('/admin/jobs');
    const toggle = await screen.findByRole('button', { name: '메뉴' });
    expect(toggle).toHaveAttribute('aria-expanded', 'false');

    await user.click(toggle);
    expect((await menu()).getByRole('link', { name: '배치' })).toBeVisible();
    await user.tab();
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('navigation', { name: '관리자 메뉴' })).toBeNull();
    expect(toggle).toHaveFocus();

    await user.click(toggle);
    await user.click((await menu()).getByRole('link', { name: '배치' }));

    expect(await screen.findByRole('heading', { name: '배치', level: 1 })).toBeVisible();
    expect(screen.queryByRole('navigation', { name: '관리자 메뉴' })).toBeNull();
  });
});
