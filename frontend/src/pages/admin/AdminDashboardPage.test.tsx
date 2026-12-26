import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  currentLocation,
  hasQuery,
  GoBackButton,
  json,
  renderAt,
  requestsOf,
  type ApiHandler,
} from '../../testing/session';
import { withFailingCodes } from '../../testing/codes';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';

const ROW = {
  month: '2026-11',
  regionCode: '47',
  regionName: '경상북도',
  postedCount: 12,
  headcountSum: 40,
  acceptedCount: 30,
  matchRate: 75.0,
  applicationCount: 55,
  settlementAmount: 4500000,
} satisfies components['schemas']['StatsRow'];

const ZERO_ROW = {
  month: '2026-12',
  regionCode: '11',
  regionName: '서울특별시',
  postedCount: 1,
  headcountSum: 0,
  acceptedCount: 0,
  matchRate: 0.0,
  applicationCount: 0,
  settlementAmount: 0,
} satisfies components['schemas']['StatsRow'];

const REGIONS = [
  { groupCode: 'REGION', code: '11', codeName: '서울특별시', sortOrder: 1, useYn: 'Y' },
  { groupCode: 'REGION', code: '47', codeName: '경상북도', sortOrder: 2, useYn: 'Y' },
] satisfies components['schemas']['CodeItem'][];

const PENDING = {
  reports: { count: 3, oldestAt: '2026-12-09T09:00:00+09:00' },
  disputes: { count: 2, oldestAt: '2026-12-11T18:00:00+09:00' },
  passwordResets: { count: 1, oldestAt: '2026-12-12T08:40:00+09:00' },
  blindedJobs: { count: 1, oldestAt: '2026-12-11T09:00:00+09:00' },
  blindedSeekerPosts: { count: 0, oldestAt: null },
} satisfies components['schemas']['PendingCounts'];

const RANGE_MESSAGE = '시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.';
const MAX_MESSAGE = '기간은 최대 366일까지 고를 수 있습니다.';
const TOO_MANY_ROWS = '엑셀로 받을 수 있는 행 수를 넘었어요. 조건을 좁혀 주세요.';

function failure(status: number, code: ErrorCode) {
  return json(status, { code, message: '', fieldErrors: [] });
}

function xlsx(name: string): Response {
  return new Response('xlsx-bytes', {
    status: 200,
    headers: { 'Content-Disposition': `attachment; filename="${name}"` },
  });
}

function dashboardApi({
  rows = [ROW, ZERO_ROW],
  stats = () => json(200, rows),
  excel = (url: string) =>
    Promise.resolve(
      xlsx(`farmlink-${url.includes('stats') ? 'stats' : 'settlements'}-20261212.xlsx`),
    ),
  failedDates = () => json(200, { targetDates: [] }),
  pending = () => json(200, PENDING),
}: {
  rows?: readonly components['schemas']['StatsRow'][];
  stats?: () => Response;
  excel?: (url: string) => Promise<Response>;
  failedDates?: () => Response;
  pending?: () => Response;
} = {}): ApiHandler {
  return ({ method, url }) => {
    if (method === 'GET' && url === '/api/codes/REGION') {
      return Promise.resolve(json(200, REGIONS));
    }
    if (method === 'GET' && hasQuery(url, '/api/admin/stats')) {
      return Promise.resolve(stats());
    }
    if (method === 'GET' && url === '/api/admin/pending-counts') {
      return Promise.resolve(pending());
    }
    if (method === 'GET' && url === '/api/admin/batch/failed-dates') {
      return Promise.resolve(failedDates());
    }
    if (method === 'GET' && url.includes('/excel')) {
      return excel(url);
    }
    return undefined;
  };
}

const BATCH_FAILURE = /일 배치가 실패했어요/;

function enter(handle: ApiHandler = dashboardApi(), path = '/admin') {
  return renderAt({ path, session: 'ADMIN', routes: <AppRoutes />, handle });
}

function statsRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) => line.startsWith('GET /api/admin/stats?'));
}

function excelRequests(fetchMock: Parameters<typeof requestsOf>[0]): string[] {
  return requestsOf(fetchMock).filter((line) => line.includes('/excel'));
}

function paramsOf(line: string | undefined): URLSearchParams {
  return new URLSearchParams(line?.split('?')[1] ?? '');
}

describe('관리자 대시보드', () => {
  const saved: string[] = [];

  beforeEach(() => {
    saved.length = 0;
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:x');
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
      this: HTMLAnchorElement,
    ) {
      saved.push(this.download);
    });
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('[BAT-01] Given 실패한 기준일 1개, When 렌더, Then 제목 아래 경고와 /admin/batch 링크 [배치 보기]가 보인다', async () => {
    enter(dashboardApi({ failedDates: () => json(200, { targetDates: ['2026-12-11'] }) }));

    expect(
      await screen.findByText(
        '2026-12-11 일 배치가 실패했어요. 배치 화면에서 실패한 단계를 확인해 주세요.',
      ),
    ).toBeVisible();
    expect(screen.getByRole('link', { name: '배치 보기' })).toHaveAttribute('href', '/admin/batch');
  });

  it('[BAT-01] Given 실패한 기준일 여러 개, When 렌더, Then 경고 하나에 기준일이 모두 보인다', async () => {
    enter(
      dashboardApi({
        failedDates: () => json(200, { targetDates: ['2026-12-08', '2026-12-10'] }),
      }),
    );

    expect(
      await screen.findByText(
        '2026-12-08, 2026-12-10 일 배치가 실패했어요. 배치 화면에서 실패한 단계를 확인해 주세요.',
      ),
    ).toBeVisible();
  });

  it('[BAT-01] Given 실패한 기준일 없음, When 렌더, Then 경고가 없다', async () => {
    enter();
    await screen.findByRole('cell', { name: '경상북도' });

    expect(screen.queryByText(BATCH_FAILURE)).toBeNull();
  });

  it('[BAT-01] Given 실패한 기준일 조회가 오류, When 렌더, Then 경고 없이 대시보드의 통계 표가 그대로 보인다', async () => {
    enter(dashboardApi({ failedDates: () => failure(500, 'INTERNAL_ERROR') }));

    expect(await screen.findByRole('cell', { name: '경상북도' })).toBeVisible();
    expect(screen.queryByText(BATCH_FAILURE)).toBeNull();
  });

  it('[ADM-02] Given URL에 기간 없음, When 렌더, Then GET /api/admin/stats에 from=이번 달 1일, to=todayKst()를 보낸다', async () => {
    const { fetchMock } = enter();
    await screen.findByRole('cell', { name: '경상북도' });

    const [line, ...rest] = statsRequests(fetchMock);
    expect(rest).toEqual([]);
    expect(paramsOf(line).get('from')).toBe('2026-12-01');
    expect(paramsOf(line).get('to')).toBe('2026-12-12');
    expect(paramsOf(line).has('regionCode')).toBe(false);
  });

  it('[ADM-02] Given URL from=2026-11-01&to=2026-11-30&regionCode=47, When 렌더, Then 같은 값으로 조회한다', async () => {
    const { fetchMock } = enter(
      dashboardApi(),
      '/admin?from=2026-11-01&to=2026-11-30&regionCode=47',
    );
    await screen.findByRole('cell', { name: '경상북도' });

    const params = paramsOf(statsRequests(fetchMock)[0]);
    expect(params.get('from')).toBe('2026-11-01');
    expect(params.get('to')).toBe('2026-11-30');
    expect(params.get('regionCode')).toBe('47');
  });

  it.each([
    ['신고', 3, '가장 오래된 신고는 3일 전에 들어왔어요.', '/admin/reports?status=RECEIVED'],
    ['출근 이의', 2, '가장 오래된 이의는 어제 들어왔어요.', '/admin/disputes?status=RECEIVED'],
    [
      '비밀번호 재설정',
      1,
      '가장 오래된 요청은 오늘 들어왔어요.',
      '/admin/members?resetRequested=true',
    ],
    ['가려진 공고', 1, '가장 오래된 공고는 어제 가려졌어요.', '/admin/jobs?blinded=true'],
    ['가려진 구직 글', 0, '기다리는 일이 없어요.', '/admin/seeker-posts?blinded=true'],
  ])(
    '[ADM-02] Given 신고 3건과 이의 2건, When 대시보드 렌더, Then 처리할 일의 %s 건수가 %i이고 누르면 거른 목록이 열린다',
    async (label, count, note, to) => {
      const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
      enter();
      const work = within(
        await within(screen.getByRole('main')).findByRole('region', { name: '처리할 일' }),
      );
      expect(await work.findByRole('heading', { name: '처리할 일 7건' })).toBeVisible();

      const link = work.getByRole('link', { name: `${count}${label}${note}` });
      await user.click(link);

      expect(currentLocation()).toBe(to);
    },
  );

  it('[ADM-02] Given 처리할 건수 조회 실패, When 렌더, Then 통계와 메뉴는 보인다', async () => {
    enter(dashboardApi({ pending: () => failure(400, 'INVALID_INPUT') }));

    expect(await screen.findByRole('cell', { name: '경상북도' })).toBeVisible();
    const work = within(screen.getByRole('main')).getByRole('region', { name: '처리할 일' });
    expect(await within(work).findByRole('button', { name: '다시 시도' })).toBeVisible();
    const menu = within(screen.getByRole('navigation', { name: '관리자 메뉴' }));
    expect(menu.getByRole('link', { name: '신고' })).toBeVisible();
  });

  it('[ADM-02] Given StatsRow 목록, When 렌더, Then 행에 month, regionName, postedCount, headcountSum, acceptedCount, matchRate(%), applicationCount, settlementAmount가 보인다', async () => {
    enter();
    await screen.findByRole('cell', { name: '경상북도' });

    const cells = within(screen.getByRole('row', { name: /경상북도/ }))
      .getAllByRole('cell')
      .map((cell) => cell.textContent);
    expect(cells).toEqual(['2026-11', '경상북도', '12', '40', '30', '75.0%', '55', '4,500,000원']);
  });

  it('[ADM-02] Given 통계 표, When 렌더, Then 숫자 열 머리글과 값만 숫자 칸이고 월·지역은 아니다', async () => {
    enter();
    await screen.findByRole('cell', { name: '경상북도' });

    const headers = screen.getAllByRole('columnheader');
    const alignedHeaders = ['공고 수', '모집 인원', '수락 인원', '매칭률', '지원 수', '정산 금액'];
    for (const header of headers) {
      if (alignedHeaders.includes(header.textContent ?? '')) {
        expect(header).toHaveClass('cell-number');
      } else {
        expect(header).not.toHaveClass('cell-number');
      }
    }
    const cells = within(screen.getByRole('row', { name: /경상북도/ })).getAllByRole('cell');
    expect(cells[0]).not.toHaveClass('cell-number');
    expect(cells[1]).not.toHaveClass('cell-number');
    for (const cell of cells.slice(2)) {
      expect(cell).toHaveClass('cell-number');
    }
  });

  it('[ADM-02] (E-09) Given matchRate 0.0, When 렌더, Then "0.0%"로 보인다', async () => {
    enter();
    await screen.findByRole('cell', { name: '서울특별시' });

    expect(within(screen.getByRole('row', { name: /서울특별시/ })).getByText('0.0%')).toBeVisible();
  });

  it('[ADM-02] Given from > to, When 적용, Then 통계를 요청하지 않고 "시작일이 종료일보다 늦습니다. 기간을 다시 고르세요."다', async () => {
    const { fetchMock } = enter();
    await screen.findByRole('cell', { name: '경상북도' });
    const before = statsRequests(fetchMock).length;

    fireEvent.change(screen.getByLabelText('시작일'), { target: { value: '2026-12-20' } });
    await userEvent
      .setup({ advanceTimers: vi.advanceTimersByTime })
      .click(screen.getByRole('button', { name: '검색' }));

    expect(await screen.findByText(RANGE_MESSAGE)).toBeVisible();
    expect(statsRequests(fetchMock)).toHaveLength(before);
  });

  it('[ADM-02] Given from~to가 통계 최대 기간과 같은 길이, When 적용, Then 조회한다. 하루 더 길면 통계 조회와 [통계 엑셀]을 요청하지 않고 기간 입력 아래 통계 기간 문구다', async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const { fetchMock } = enter();
    await screen.findByRole('cell', { name: '경상북도' });

    fireEvent.change(screen.getByLabelText('시작일'), { target: { value: '2025-12-01' } });
    fireEvent.change(screen.getByLabelText('종료일'), { target: { value: '2026-12-01' } });
    await user.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() => expect(statsRequests(fetchMock)).toHaveLength(2));
    expect(paramsOf(statsRequests(fetchMock)[1]).get('from')).toBe('2025-12-01');
    expect(screen.queryByText(MAX_MESSAGE)).toBeNull();

    fireEvent.change(screen.getByLabelText('시작일'), { target: { value: '2025-11-30' } });
    await user.click(screen.getByRole('button', { name: '검색' }));

    expect(await screen.findByText(MAX_MESSAGE)).toBeVisible();
    expect(screen.getByRole('button', { name: '통계 엑셀' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(statsRequests(fetchMock)).toHaveLength(2);
    expect(excelRequests(fetchMock)).toEqual([]);
  });

  it('[ADM-02] Given 0건, When 렌더, Then "기간에 맞는 통계가 없어요."다', async () => {
    enter(dashboardApi({ rows: [] }));

    expect(await screen.findByText('기간에 맞는 통계가 없어요.')).toBeVisible();
  });

  it('[ADM-02] Given 모집·수락 크기가 다른 두 행, When 렌더, Then 기간 합계 카드가 합계와 단순 평균과 다른 매칭률을 순서대로 보인다', async () => {
    const first = {
      ...ROW,
      postedCount: 3,
      headcountSum: 10,
      acceptedCount: 8,
      matchRate: 80.0,
      applicationCount: 5,
      settlementAmount: 100000,
    } satisfies components['schemas']['StatsRow'];
    const second = {
      ...ROW,
      month: '2026-12',
      regionCode: '11',
      regionName: '서울특별시',
      postedCount: 2,
      headcountSum: 30,
      acceptedCount: 10,
      matchRate: 33.3,
      applicationCount: 7,
      settlementAmount: 250000,
    } satisfies components['schemas']['StatsRow'];
    enter(dashboardApi({ rows: [first, second] }));
    await screen.findByRole('cell', { name: '경상북도' });

    const card = screen.getByRole('region', { name: '기간 합계' });
    const labels = within(card)
      .getAllByText(/^(공고 수|매칭률|지원 수|정산 금액)$/)
      .map((label) => label.textContent);
    expect(labels).toEqual(['공고 수', '매칭률', '지원 수', '정산 금액']);
    expect(within(card).getByText('5')).toBeVisible();
    expect(within(card).getByText('45.0%')).toBeVisible();
    expect(within(card).getByText('12')).toBeVisible();
    expect(within(card).getByText('350,000원')).toBeVisible();
  });

  it('[ADM-02] Given 수락 1과 모집 16, When 렌더, Then 매칭률을 HALF_UP으로 반올림해 "6.3%"다', async () => {
    const first = {
      ...ROW,
      postedCount: 1,
      headcountSum: 16,
      acceptedCount: 1,
      matchRate: 6.3,
      applicationCount: 0,
      settlementAmount: 0,
    } satisfies components['schemas']['StatsRow'];
    const second = {
      ...ZERO_ROW,
      month: '2026-12',
      regionCode: '11',
      regionName: '서울특별시',
    } satisfies components['schemas']['StatsRow'];
    enter(dashboardApi({ rows: [first, second] }));
    await screen.findByRole('cell', { name: '경상북도' });

    const card = screen.getByRole('region', { name: '기간 합계' });
    expect(within(card).getByText('6.3%')).toBeVisible();
  });

  it('[ADM-02] Given 모든 행의 headcountSum이 0, When 렌더, Then 기간 합계 매칭률은 "0.0%"다', async () => {
    const other = {
      ...ZERO_ROW,
      month: '2026-11',
      regionCode: '47',
      regionName: '경상북도',
    } satisfies components['schemas']['StatsRow'];
    enter(dashboardApi({ rows: [other, ZERO_ROW] }));
    await screen.findByRole('cell', { name: '경상북도' });

    const card = screen.getByRole('region', { name: '기간 합계' });
    expect(within(card).getByText('0.0%')).toBeVisible();
  });

  it('[ADM-02] Given 행이 하나, When 렌더, Then "기간 합계"가 없다', async () => {
    enter(dashboardApi({ rows: [ROW] }));
    await screen.findByRole('cell', { name: '경상북도' });

    expect(screen.queryByRole('region', { name: '기간 합계' })).toBeNull();
  });

  it('[ADM-02] Given 0건, When 렌더, Then "기간 합계"가 없다', async () => {
    enter(dashboardApi({ rows: [] }));
    await screen.findByText('기간에 맞는 통계가 없어요.');

    expect(screen.queryByRole('region', { name: '기간 합계' })).toBeNull();
  });

  it('[ADM-02] Given 통계 조회 오류, When 렌더, Then "기간 합계"가 없다', async () => {
    enter(dashboardApi({ stats: () => failure(404, 'NOT_FOUND') }));
    await screen.findByText('요청한 내용을 찾을 수 없어요');

    expect(screen.queryByRole('region', { name: '기간 합계' })).toBeNull();
  });

  it('[ADM-02] Given 통계 조회가 400 INVALID_INPUT, When 렌더, Then INVALID_INPUT 폼 상단 문구다', async () => {
    enter(dashboardApi({ stats: () => failure(400, 'INVALID_INPUT') }));

    expect(
      (await screen.findByText('입력값을 확인해 주세요.')).closest('[role="alert"]'),
    ).not.toBeNull();
  });

  it.each([
    ['from', '시작일', '시작일 형식이 올바르지 않습니다.'],
    ['to', '종료일', '종료일은 오늘 이후로 정할 수 없습니다.'],
  ])(
    '[ADM-02] Given 통계 조회가 400 INVALID_INPUT이고 fieldErrors에 %s, When 렌더, Then 서버 message를 그 입력 아래에 보이고 폼 상단 문구는 없다',
    async (field, label, message) => {
      enter(
        dashboardApi({
          stats: () =>
            json(400, { code: 'INVALID_INPUT', message: '', fieldErrors: [{ field, message }] }),
        }),
      );

      expect(await screen.findByText(message)).toBeVisible();
      expect(screen.getByLabelText(label)).toHaveAccessibleDescription(message);
      expect(screen.queryByText('입력값을 확인해 주세요.')).toBeNull();
    },
  );

  it('[ADM-02] Given 통계 조회가 400 INVALID_INPUT이고 화면에 없는 field, When 렌더, Then 폼 상단 문구다', async () => {
    enter(
      dashboardApi({
        stats: () =>
          json(400, {
            code: 'INVALID_INPUT',
            message: '',
            fieldErrors: [{ field: 'unknown', message: '서버 문구' }],
          }),
      }),
    );

    expect(
      (await screen.findByText('입력값을 확인해 주세요.')).closest('[role="alert"]'),
    ).not.toBeNull();
    expect(screen.queryByText('서버 문구')).toBeNull();
  });

  it('[ADM-03] Given [통계 엑셀], When 클릭, Then 같은 from, to, regionCode로 GET /api/admin/stats/excel을 부르고 응답 Content-Disposition의 파일명으로 저장한다', async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const { fetchMock } = enter(
      dashboardApi(),
      '/admin?from=2026-11-01&to=2026-11-30&regionCode=47',
    );
    await screen.findByRole('cell', { name: '경상북도' });

    await user.click(screen.getByRole('button', { name: '통계 엑셀' }));

    await waitFor(() => expect(saved).toEqual(['farmlink-stats-20261212.xlsx']));
    const [line] = excelRequests(fetchMock);
    expect(line?.startsWith('GET /api/admin/stats/excel?')).toBe(true);
    const params = paramsOf(line);
    expect(Object.fromEntries(params)).toEqual({
      from: '2026-11-01',
      to: '2026-11-30',
      regionCode: '47',
    });
  });

  it('[ADM-03] Given [정산 엑셀], When 클릭, Then from, to만 담아 GET /api/admin/settlements/excel을 부른다', async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const { fetchMock } = enter(
      dashboardApi(),
      '/admin?from=2026-11-01&to=2026-11-30&regionCode=47',
    );
    await screen.findByRole('cell', { name: '경상북도' });

    await user.click(screen.getByRole('button', { name: '정산 엑셀' }));

    await waitFor(() => expect(saved).toEqual(['farmlink-settlements-20261212.xlsx']));
    const [line] = excelRequests(fetchMock);
    expect(line?.startsWith('GET /api/admin/settlements/excel?')).toBe(true);
    expect(Object.fromEntries(paramsOf(line))).toEqual({ from: '2026-11-01', to: '2026-11-30' });
  });

  it('[ADM-03] Given 내려받는 중, When 응답 대기, Then 버튼이 처리 중 표시이고 비활성이다', async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    enter(dashboardApi({ excel: () => new Promise<Response>(() => {}) }));
    await screen.findByRole('cell', { name: '경상북도' });

    await user.click(screen.getByRole('button', { name: '통계 엑셀' }));

    const busy = screen.getByRole('button', { name: '통계 엑셀' });
    await waitFor(() => expect(busy).toHaveAttribute('aria-disabled', 'true'));
    expect(busy).toHaveAttribute('aria-busy', 'true');
    expect(saved).toEqual([]);
  });

  it('[ADM-03] Given 엑셀 응답이 409 TOO_MANY_ROWS JSON, When 클릭, Then TOO_MANY_ROWS 토스트와 필터 영역 강조다', async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    enter(dashboardApi({ excel: () => Promise.resolve(failure(409, 'TOO_MANY_ROWS')) }));
    await screen.findByRole('cell', { name: '경상북도' });
    const filters = screen.getByRole('form', { name: '통계 검색' });
    expect(filters).not.toHaveAttribute('data-highlighted');

    await user.click(screen.getByRole('button', { name: '통계 엑셀' }));

    expect(await screen.findByText(TOO_MANY_ROWS)).toBeVisible();
    expect(filters).toHaveAttribute('data-highlighted', 'true');
    expect(saved).toEqual([]);
  });

  it('[ADM-03] Given TOO_MANY_ROWS 강조 중, When 검색 제출 없이 URL 검색 조건이 바뀜, Then 강조가 풀린다', async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderAt({
      path: '/admin',
      session: 'ADMIN',
      routes: (
        <>
          <AppRoutes />
          <GoBackButton to="/admin?from=2026-11-01&to=2026-11-30" />
        </>
      ),
      handle: dashboardApi({ excel: () => Promise.resolve(failure(409, 'TOO_MANY_ROWS')) }),
    });
    await screen.findByRole('cell', { name: '경상북도' });
    await user.click(screen.getByRole('button', { name: '통계 엑셀' }));
    await waitFor(() =>
      expect(screen.getByRole('form', { name: '통계 검색' })).toHaveAttribute(
        'data-highlighted',
        'true',
      ),
    );

    await user.click(screen.getByRole('button', { name: '주소 이동' }));

    await waitFor(() =>
      expect(screen.getByRole('form', { name: '통계 검색' })).not.toHaveAttribute(
        'data-highlighted',
      ),
    );
  });

  it('[ADM-03] Given 엑셀 응답이 500, When 클릭, Then 5xx 토스트이고 파일을 저장하지 않는다', async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    enter(dashboardApi({ excel: () => Promise.resolve(failure(500, 'INTERNAL_ERROR')) }));
    await screen.findByRole('cell', { name: '경상북도' });

    await user.click(screen.getByRole('button', { name: '정산 엑셀' }));

    expect(await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')).toBeVisible();
    expect(saved).toEqual([]);
  });
});

describe('관리자 대시보드 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[ADM-02] Given 받은 통계, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter();
    await screen.findByRole('cell', { name: '경상북도' });

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(2));
    expect(screen.getByRole('cell', { name: '경상북도' })).toBeVisible();
  });
});

describe('관리자 대시보드 코드 조회 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[ADM-02] Given 지역 코드 조회 실패, When 대시보드 진입, Then 통계는 보이고 지역 필터만 끈다', async () => {
    enter(withFailingCodes(new Set(['REGION']), dashboardApi()));

    expect(await screen.findByRole('cell', { name: '경상북도' })).toBeVisible();
    expect(screen.getByText('지역 목록을 불러오지 못해 지금은 고를 수 없어요.')).toBeVisible();
    expect(screen.getByRole('combobox', { name: '지역' })).toHaveAttribute('aria-disabled', 'true');
  });
});
