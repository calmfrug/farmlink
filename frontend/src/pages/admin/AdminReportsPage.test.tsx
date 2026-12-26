import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { hasQuery, json, renderAt, requestsOf, type ApiHandler } from '../../testing/session';
import { withFailingCodes } from '../../testing/codes';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';

const REPORT = {
  id: 31,
  target: { id: 9, name: '최민수' },
  reasonType: 'R1',
  reasonName: '노쇼',
  content: '약속한 날 나오지 않았습니다.',
  jobPostId: 101,
  jobTitle: '사과 수확 일손 구합니다',
  applicationId: null,
  status: 'RECEIVED',
  adminComment: null,
  createdAt: '2026-12-05T10:00:00+09:00',
  processedAt: null,
} satisfies components['schemas']['ReportItem'];

const DISMISSED = {
  id: 30,
  target: { id: 8, name: '박일꾼' },
  reasonType: 'R2',
  reasonName: '욕설',
  content: '욕설을 했습니다.',
  jobPostId: null,
  jobTitle: null,
  applicationId: null,
  status: 'DISMISSED',
  adminComment: null,
  createdAt: '2026-12-01T09:00:00+09:00',
  processedAt: null,
} satisfies components['schemas']['ReportItem'];

const CODES = [
  { groupCode: 'REPORT_REASON', code: 'R1', codeName: '노쇼', sortOrder: 1, useYn: 'Y' },
  { groupCode: 'REPORT_REASON', code: 'R2', codeName: '욕설', sortOrder: 2, useYn: 'Y' },
] satisfies components['schemas']['CodeItem'][];

function page<T>(content: readonly T[]) {
  return { content: [...content], page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function reportsApi(
  content: readonly components['schemas']['ReportItem'][] = [REPORT, DISMISSED],
): ApiHandler {
  return ({ method, url }) => {
    if (method === 'GET' && url === '/api/codes/REPORT_REASON') {
      return Promise.resolve(json(200, CODES));
    }
    if (method === 'GET' && hasQuery(url, '/api/admin/reports')) {
      return Promise.resolve(json(200, page(content)));
    }
    return undefined;
  };
}

function enter(path = '/admin/reports', content?: readonly components['schemas']['ReportItem'][]) {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle: reportsApi(content) });
}

function listRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) => line.startsWith('GET /api/admin/reports?'));
}

function paramsOf(line: string | undefined): URLSearchParams {
  return new URLSearchParams(line?.split('?')[1] ?? '');
}

const RANGE_MESSAGE = '시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.';
const MAX_MESSAGE = '기간은 최대 366일까지 고를 수 있습니다.';

describe('관리자 신고 목록', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-04] Given ReportItem 목록, When 렌더, Then 행에 id(/admin/reports/:id 링크), target.name, reasonName, jobTitle, status 배지, createdAt이 보인다', async () => {
    enter();
    const link = await screen.findByRole('link', { name: '#31' });

    expect(link).toHaveAttribute('href', '/admin/reports/31');
    const row = within(screen.getByRole('row', { name: /사과 수확 일손 구합니다/ }));
    expect(row.getByText('최민수')).toBeVisible();
    expect(row.getByText('노쇼')).toBeVisible();
    expect(row.getByText('접수')).toBeVisible();
    expect(row.getByText(/^2026-12-05 \d{2}:\d{2}$/)).toBeVisible();
    const other = within(screen.getByRole('row', { name: /박일꾼/ }));
    expect(other.getByText('기각')).toBeVisible();
    expect(other.getByRole('link', { name: '#30' })).toHaveAttribute('href', '/admin/reports/30');
  });

  it('[RPT-03] Given 공고 신고·구직 글 신고·글 없는 신고, When 목록을 그림, Then 글 제목 열에 각각 공고 제목, 구직 글 제목, "-"가 보인다', async () => {
    const seekerReport = {
      ...DISMISSED,
      id: 32,
      target: { id: 10, name: '김구직' },
      seekerPostId: 5,
      seekerPostTitle: '주말 사과 수확 가능해요',
    } satisfies components['schemas']['ReportItem'];
    enter('/admin/reports', [REPORT, seekerReport, DISMISSED]);
    await screen.findByRole('link', { name: '#31' });

    const titleOf = (name: RegExp) =>
      within(screen.getByRole('row', { name })).getAllByRole('cell')[3];
    expect(titleOf(/최민수/)).toHaveTextContent(/^사과 수확 일손 구합니다$/);
    expect(titleOf(/김구직/)).toHaveTextContent(/^주말 사과 수확 가능해요$/);
    expect(titleOf(/박일꾼/)).toHaveTextContent(/^-$/);
  });

  it('[RPT-04] Given URL status=RECEIVED&reasonType=R1&from=2026-12-01&to=2026-12-31&page=2, When 렌더, Then GET /api/admin/reports에 같은 키와 page=1이다', async () => {
    const { fetchMock } = enter(
      '/admin/reports?status=RECEIVED&reasonType=R1&from=2026-12-01&to=2026-12-31&page=2',
    );
    await screen.findByRole('link', { name: '#31' });

    const params = paramsOf(listRequests(fetchMock)[0]);
    expect(Object.fromEntries(params)).toEqual({
      status: 'RECEIVED',
      reasonType: 'R1',
      from: '2026-12-01',
      to: '2026-12-31',
      page: '1',
    });
  });

  it('[RPT-04] Given from > to, When 적용, Then 요청하지 않고 기간 입력 아래 5절 기간 문구다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter();
    await screen.findByRole('link', { name: '#31' });
    const before = listRequests(fetchMock).length;

    fireEvent.change(screen.getByLabelText('접수일 시작'), { target: { value: '2026-12-20' } });
    fireEvent.change(screen.getByLabelText('접수일 종료'), { target: { value: '2026-12-10' } });
    await user.click(screen.getByRole('button', { name: '검색' }));

    expect(await screen.findByText(RANGE_MESSAGE)).toBeVisible();
    expect(listRequests(fetchMock)).toHaveLength(before);
  });

  it('[RPT-04] Given from~to의 양 끝 포함 일수가 PRD 6절 최대 기간과 같음, When 적용, Then 조회한다. 하루 더 길면 요청하지 않고 기간 입력 아래 5절 최대 기간 문구다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter();
    await screen.findByRole('link', { name: '#31' });

    fireEvent.change(screen.getByLabelText('접수일 시작'), { target: { value: '2026-01-01' } });
    fireEvent.change(screen.getByLabelText('접수일 종료'), { target: { value: '2027-01-02' } });
    await user.click(screen.getByRole('button', { name: '검색' }));
    expect(await screen.findByText(MAX_MESSAGE)).toBeVisible();
    expect(listRequests(fetchMock)).toHaveLength(1);

    fireEvent.change(screen.getByLabelText('접수일 종료'), { target: { value: '2027-01-01' } });
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    const params = paramsOf(listRequests(fetchMock)[1]);
    expect(params.get('from')).toBe('2026-01-01');
    expect(params.get('to')).toBe('2027-01-01');
    expect(screen.queryByText(MAX_MESSAGE)).toBeNull();
  });

  it('[RPT-04] Given 0건, When 렌더, Then "조건에 맞는 신고가 없어요."다', async () => {
    enter('/admin/reports', []);

    expect(await screen.findByText('조건에 맞는 신고가 없어요.')).toBeVisible();
  });
});

describe('관리자 신고 목록 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-04] Given 받은 신고 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter();
    await screen.findByRole('link', { name: '#31' });

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(1));
    expect(screen.getByRole('link', { name: '#31' })).toBeVisible();
  });
});

describe('관리자 신고 목록 코드 조회 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-04] Given 사유 코드 조회가 실패하고 URL에 사유 조건이 있음, When 신고 목록 진입, Then 목록은 보이고 사유 필터만 끄며 조건을 지울 수 있다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = renderAt({
      path: '/admin/reports?reasonType=R1',
      session: 'ADMIN',
      routes: <AppRoutes />,
      handle: withFailingCodes(new Set(['REPORT_REASON']), reportsApi()),
    });

    expect(await screen.findByRole('link', { name: '#31' })).toBeVisible();
    expect(screen.getByText('사유 유형 목록을 불러오지 못해 지금은 고를 수 없어요.')).toBeVisible();
    const reason = screen.getByRole('combobox', { name: '사유 유형' });
    expect(reason).toHaveAttribute('aria-disabled', 'true');
    expect(reason).toHaveTextContent('적용된 조건');
    expect(paramsOf(listRequests(fetchMock)[0]).get('reasonType')).toBe('R1');

    await user.click(screen.getByRole('button', { name: '사유 유형 조건 1개 지우기' }));

    await waitFor(() => expect(listRequests(fetchMock)).toHaveLength(2));
    expect(paramsOf(listRequests(fetchMock)[1]).has('reasonType')).toBe(false);
  });
});
