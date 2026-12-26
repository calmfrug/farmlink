import { screen, within, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { hasQuery, json, renderAt, type ApiHandler } from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';

const RECEIVED = {
  id: 1,
  target: { id: 12, name: '최농부' },
  reasonType: 'NO_SHOW',
  reasonName: '노쇼',
  content: '약속한 시간에 나타나지 않았습니다.',
  jobPostId: 101,
  jobTitle: '사과 수확 일손 구합니다',
  status: 'RECEIVED',
  adminComment: null,
  createdAt: '2099-12-15T09:30:00+09:00',
  processedAt: null,
} satisfies components['schemas']['ReportItem'];

const ACCEPTED = {
  ...RECEIVED,
  id: 2,
  target: { id: 13, name: '이영희' },
  reasonName: '폭언',
  jobPostId: null,
  jobTitle: null,
  status: 'ACCEPTED',
  adminComment: '확인했습니다.',
  processedAt: '2099-12-16T11:45:00+09:00',
} satisfies components['schemas']['ReportItem'];

const DISMISSED = {
  ...ACCEPTED,
  id: 3,
  target: { id: 14, name: '박과수' },
  status: 'DISMISSED',
} satisfies components['schemas']['ReportItem'];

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

function reportsApi(
  items: readonly components['schemas']['ReportItem'][],
  sent: Sent[] = [],
): ApiHandler {
  return (request) => {
    if (request.method === 'GET' && hasQuery(request.url, '/api/reports/mine')) {
      sent.push(request);
      return Promise.resolve(json(200, page(items)));
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/my/reports') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

async function row(name: string): Promise<HTMLElement> {
  const cell = await screen.findByText(name);
  const tableRow = cell.closest('tr');
  if (tableRow === null) {
    throw new Error(`${name} 행이 없습니다.`);
  }
  return tableRow;
}

describe('내 신고 /my/reports', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-03] Given ReportItem 목록, When 렌더, Then 행에 target.name, reasonName, jobTitle, status 배지(접수/승인/기각), createdAt, adminComment, processedAt이 보인다', async () => {
    enter(reportsApi([RECEIVED, ACCEPTED, DISMISSED]));

    const received = within(await row('최농부'));
    expect(received.getByText('노쇼')).toBeVisible();
    expect(received.getByText('사과 수확 일손 구합니다')).toBeVisible();
    expect(received.getByText('접수')).toBeVisible();
    expect(received.getByText('2099-12-15 09:30')).toBeVisible();

    const accepted = within(await row('이영희'));
    expect(accepted.getByText('폭언')).toBeVisible();
    expect(accepted.getByText('승인')).toBeVisible();
    expect(accepted.getByText('확인했습니다.')).toBeVisible();
    expect(accepted.getByText('2099-12-16 11:45')).toBeVisible();

    expect(within(await row('박과수')).getByText('기각')).toBeVisible();
  });

  it('[RPT-03] Given jobTitle null, When 렌더, Then 공고 칸이 "-"다', async () => {
    enter(reportsApi([ACCEPTED]));
    const cells = within(await row('이영희')).getAllByRole('cell');

    expect(cells[2]).toHaveTextContent(/^-$/);
  });

  it('[RPT-03] Given 공고 신고·구직 글 신고·글 없는 신고, When 목록을 그림, Then 글 제목 열에 각각 공고 제목, 구직 글 제목, "-"가 보인다', async () => {
    const seekerReport = {
      ...ACCEPTED,
      id: 4,
      target: { id: 15, name: '김구직' },
      seekerPostId: 5,
      seekerPostTitle: '주말 사과 수확 가능해요',
    } satisfies components['schemas']['ReportItem'];
    enter(reportsApi([RECEIVED, seekerReport, ACCEPTED]));

    const cellOf = async (name: string) => within(await row(name)).getAllByRole('cell')[2];
    expect(await cellOf('최농부')).toHaveTextContent(/^사과 수확 일손 구합니다$/);
    expect(await cellOf('김구직')).toHaveTextContent(/^주말 사과 수확 가능해요$/);
    expect(await cellOf('이영희')).toHaveTextContent(/^-$/);
  });

  it('[RPT-03] Given 행, When 렌더, Then 버튼이 없다', async () => {
    enter(reportsApi([RECEIVED]));
    const cells = within(await row('최농부'));

    expect(cells.queryAllByRole('button')).toEqual([]);
  });

  it('[RPT-03] Given 0건, When 렌더, Then "접수한 신고가 없어요."다', async () => {
    enter(reportsApi([]));

    expect(await screen.findByText('접수한 신고가 없어요.')).toBeVisible();
  });

  it('[RPT-03] Given URL page=2, When 렌더, Then GET /api/reports/mine에 page=1이다', async () => {
    const sent: Sent[] = [];
    enter(reportsApi([RECEIVED], sent), '/my/reports?page=2');
    await screen.findByText('최농부');

    expect(new URLSearchParams(sent[0]?.url.split('?')[1]).get('page')).toBe('1');
  });
});

describe('내 신고 /my/reports 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-03] Given 받은 신고 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(reportsApi([RECEIVED]));
    await row('최농부');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(await row('최농부')).toBeVisible();
  });
});
