import { type BoundFunctions, type queries, screen, waitFor, within } from '@testing-library/react';
import userEvent, { type UserEvent } from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { json, renderAt, requestsOf, type ApiHandler } from '../../testing/session';

const BASE = {
  regionCode: '47',
  regionName: '경북',
  workTypeCode: null,
  workTypeName: null,
  desiredWage: 120000,
  availableDayCount: 2,
  firstAvailableDate: '2099-12-15',
  lastAvailableDate: '2099-12-17',
  createdAt: '2099-12-01T09:40:00+09:00',
  inProgress: true,
  seeker: { id: 1, name: '김농부', gradeCode: 'SPROUT', avgRating: null, completedCount: 0 },
};

const OPEN = { ...BASE, id: 1, title: '열린 구직 글', status: 'OPEN', hiddenReason: null };
const CLOSED = { ...BASE, id: 2, title: '닫힌 구직 글', status: 'CLOSED', hiddenReason: null };
const HIDDEN = {
  ...BASE,
  id: 3,
  title: '내려간 구직 글',
  status: 'HIDDEN',
  hiddenReason: '부적절한 소개 문구입니다.',
};

type Sent = { method: string; url: string };

function page(content: readonly unknown[]) {
  return {
    content,
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
  };
}

function mineApi(posts: readonly unknown[], sent: Sent[] = []): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url.startsWith('/api/seeker-posts/mine')) {
      sent.push(request);
      return Promise.resolve(json(200, page(posts)));
    }
    if (method === 'POST' && url === '/api/seeker-posts/1/close') {
      sent.push(request);
      return Promise.resolve(json(200, { ...OPEN, status: 'CLOSED' }));
    }
    return undefined;
  };
}

function enter(handle: ApiHandler) {
  return renderAt({ path: '/my/seeker-posts', session: 'USER', routes: <AppRoutes />, handle });
}

async function row(title: string): Promise<HTMLElement> {
  const cell = await screen.findByText(title);
  const tableRow = cell.closest('tr');
  if (tableRow === null) {
    throw new Error(`${title} 행이 없습니다.`);
  }
  return tableRow;
}

async function openMore(
  user: UserEvent,
  cells: BoundFunctions<typeof queries>,
): Promise<HTMLElement> {
  const more = cells.getByRole('button', { name: '더보기' });
  await user.click(more);
  const menu = document.getElementById(more.getAttribute('aria-controls') ?? '');
  if (menu === null) {
    throw new Error('더보기 메뉴가 없습니다.');
  }
  return menu;
}

describe('내 구직 글 /my/seeker-posts', () => {
  it('[RPT-08] Given blindedAt이 있는 내 구직 글, When 내 구직 글 렌더, Then 상태 배지 옆에 "검토 중" 배지가 보인다', async () => {
    enter(mineApi([{ ...OPEN, blindedAt: '2099-12-02T10:30:00+09:00' }, CLOSED]));
    const blinded = within(await row(OPEN.title));
    const plain = within(await row(CLOSED.title));

    expect(blinded.getByText('게시중')).toBeVisible();
    expect(blinded.getByText('검토 중')).toBeVisible();
    expect(plain.queryByText('검토 중')).toBeNull();
  });

  it('(ID 없음) Given OPEN 구직 글 행, When "더보기"를 누름, Then 메뉴에 [마감]만 있고 [수정]은 행의 링크 버튼이다', async () => {
    const user = userEvent.setup();
    enter(mineApi([OPEN]));
    const cells = within(await row(OPEN.title));

    const more = cells.getByRole('button', { name: '더보기' });
    expect(more).toHaveAttribute('aria-expanded', 'false');
    const menu = await openMore(user, cells);
    expect(more).toHaveAttribute('aria-expanded', 'true');
    expect(menu).toBeVisible();

    expect(
      within(menu)
        .getAllByRole('menuitem')
        .map((item) => item.textContent),
    ).toEqual(['마감']);
    expect(cells.getByRole('link', { name: '수정' })).toBeVisible();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[SEK-01] Given 내 구직 글 OPEN·CLOSED·HIDDEN, When 목록, Then 배지 라벨이 5절과 같고 OPEN만 [수정]·[마감]이 있으며 HIDDEN 행 아래에 사유가 보인다', async () => {
    enter(mineApi([OPEN, CLOSED, HIDDEN]));

    const open = within(await row(OPEN.title));
    const closed = within(await row(CLOSED.title));
    const hidden = within(await row(HIDDEN.title));

    expect(open.getByText('게시중')).toBeVisible();
    expect(closed.getByText('마감')).toBeVisible();
    expect(hidden.getByText('내림')).toBeVisible();
    expect(open.getByRole('link', { name: '수정' })).toHaveAttribute('href', '/seekers/1/edit');
    expect(open.getByRole('button', { name: '더보기' })).toBeVisible();
    for (const other of [closed, hidden]) {
      expect(other.queryByRole('link', { name: '수정' })).not.toBeInTheDocument();
      expect(other.queryByRole('button', { name: '더보기' })).not.toBeInTheDocument();
    }
    expect(screen.getByText('관리자가 내렸어요. 사유: 부적절한 소개 문구입니다.')).toBeVisible();
  });

  it('[SEK-01] Given OPEN 글, When [마감] 모달 확인, Then POST /api/seeker-posts/{id}/close 후 토스트 "구직 글을 마감했어요"와 목록 새로고침이다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(mineApi([OPEN]));
    const cells = within(await row(OPEN.title));

    const menu = await openMore(user, cells);
    await user.click(within(menu).getByRole('menuitem', { name: '마감' }));
    const dialog = within(screen.getByRole('alertdialog', { name: '구직 글을 마감할까요?' }));
    expect(dialog.getByText('마감해도 이미 받은 제안에는 응답할 수 있어요.')).toBeVisible();
    await user.click(dialog.getByRole('button', { name: '마감' }));

    expect(await screen.findByText('구직 글을 마감했어요')).toBeVisible();
    expect(requestsOf(fetchMock)).toContain('POST /api/seeker-posts/1/close');
    await waitFor(() =>
      expect(
        requestsOf(fetchMock).filter((request) => request.startsWith('GET /api/seeker-posts/mine'))
          .length,
      ).toBe(2),
    );
  });

  it('[SEK-01] Given 0건, When 목록, Then 빈 상태 문구와 [구직 글 쓰기] 링크가 보인다', async () => {
    enter(mineApi([]));

    expect(await screen.findByText('올린 구직 글이 없어요.')).toBeVisible();
    expect(screen.getByRole('link', { name: '구직 글 쓰기' })).toHaveAttribute(
      'href',
      '/seekers/new',
    );
  });
});
