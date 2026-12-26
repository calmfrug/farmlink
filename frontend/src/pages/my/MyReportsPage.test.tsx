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

async function row(title: string): Promise<HTMLElement> {
  const heading = await screen.findByRole('heading', { name: title });
  const item = heading.closest('li');
  if (item === null) {
    throw new Error(`${title} 행이 없습니다.`);
  }
  return item;
}

describe('내 신고 /my/reports', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-03] Given ReportItem 목록, When 렌더, Then 행에 target.name과 reasonName을 담은 제목, jobTitle, status 배지(접수/승인/기각), createdAt, adminComment, processedAt이 보인다', async () => {
    enter(reportsApi([RECEIVED, ACCEPTED, DISMISSED]));

    const received = within(await row('최농부 님, 노쇼'));
    expect(received.getByText('사과 수확 일손 구합니다')).toBeVisible();
    expect(received.getByText('접수')).toBeVisible();
    expect(received.getByText('2099-12-15 09:30에 접수')).toBeVisible();

    const accepted = within(await row('이영희 님, 폭언'));
    expect(accepted.getByText('승인')).toBeVisible();
    expect(accepted.getByText('처리 사유: 확인했습니다.')).toBeVisible();
    expect(accepted.getByText('2099-12-16 11:45에 처리')).toBeVisible();

    expect(within(await row('박과수 님, 폭언')).getByText('기각')).toBeVisible();
  });

  it('[RPT-03] Given 공고 신고·구직 글 신고·글 없는 신고, When 목록을 그림, Then 제목 아래 첫 글에 각각 공고 제목, 구직 글 제목이 보이고 글이 없으면 접수 일시부터 보인다', async () => {
    const seekerReport = {
      ...ACCEPTED,
      id: 4,
      target: { id: 15, name: '김구직' },
      seekerPostId: 5,
      seekerPostTitle: '주말 사과 수확 가능해요',
    } satisfies components['schemas']['ReportItem'];
    enter(reportsApi([RECEIVED, seekerReport, ACCEPTED]));

    const firstNoteOf = async (title: string) =>
      (await row(title)).querySelector('.row-note')?.firstElementChild;
    expect(await firstNoteOf('최농부 님, 노쇼')).toHaveTextContent(/^사과 수확 일손 구합니다$/);
    expect(await firstNoteOf('김구직 님, 폭언')).toHaveTextContent(/^주말 사과 수확 가능해요$/);
    expect(await firstNoteOf('이영희 님, 폭언')).toHaveTextContent(/^2099-12-15 09:30에 접수$/);
  });

  it('[RPT-03] Given 처리 전 신고, When 렌더, Then 처리 사유와 처리 일시 자리가 없다', async () => {
    enter(reportsApi([RECEIVED]));

    const received = within(await row('최농부 님, 노쇼'));
    expect(received.queryByText(/처리/)).not.toBeInTheDocument();
  });

  it('[RPT-03] Given 행, When 렌더, Then 버튼이 없다', async () => {
    enter(reportsApi([RECEIVED]));
    const cells = within(await row('최농부 님, 노쇼'));

    expect(cells.queryAllByRole('button')).toEqual([]);
  });

  it('[RPT-03] Given 0건, When 렌더, Then "접수한 신고가 없어요."다', async () => {
    enter(reportsApi([]));

    expect(await screen.findByText('접수한 신고가 없어요.')).toBeVisible();
  });

  it('[RPT-03] Given URL page=2, When 렌더, Then GET /api/reports/mine에 page=1이다', async () => {
    const sent: Sent[] = [];
    enter(reportsApi([RECEIVED], sent), '/my/reports?page=2');
    await row('최농부 님, 노쇼');

    expect(new URLSearchParams(sent[0]?.url.split('?')[1]).get('page')).toBe('1');
  });
});

describe('내 신고 /my/reports 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-03] Given 받은 신고 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(reportsApi([RECEIVED]));
    await row('최농부 님, 노쇼');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(await row('최농부 님, 노쇼')).toBeVisible();
  });
});
