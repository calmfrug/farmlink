import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { json, renderAt, requestsOf, type ApiHandler } from '../../testing/session';

const JOB = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  status: 'OPEN',
  firstWorkDate: '2026-12-10',
  lastWorkDate: '2026-12-14',
  dailyWage: 120000,
};

const APPLICANT = {
  id: 22,
  name: '최민수',
  phone: '010-0000-0005',
  gradeCode: 'NORMAL',
  avgRating: 3.8,
  completedCount: 5,
  noShowCount90d: 1,
};

const APPLICATION = {
  id: 50,
  status: 'ACCEPTED',
  canceledBy: null,
  appliedAt: '2026-12-02T10:15:00+09:00',
  job: JOB,
  poster: null,
  applicant: APPLICANT,
  reviewable: false,
  myReviewWritten: false,
};

type Schedule = {
  id: number;
  applicationId: number;
  workDate: string;
  attendance: 'PENDING' | 'ATTENDED' | 'NO_SHOW' | 'DISPUTED';
  checkedBy: 'POSTER' | 'SYSTEM' | null;
  checkedAt: string | null;
  noShowFrom: string;
};

function schedule(id: number, workDate: string, overrides: Partial<Schedule> = {}): Schedule {
  return {
    id,
    applicationId: 50,
    workDate,
    attendance: 'PENDING',
    checkedBy: null,
    checkedAt: null,
    noShowFrom: `${workDate}T09:00:00+09:00`,
    ...overrides,
  };
}

const ATTENDED = schedule(601, '2026-12-10', { attendance: 'ATTENDED', checkedBy: 'POSTER' });
const AUTO_NO_SHOW = schedule(602, '2026-12-11', { attendance: 'NO_SHOW', checkedBy: 'SYSTEM' });
const TODAY = schedule(603, '2026-12-12');

const INVALID_STATE = '현재 상태에서는 처리할 수 없습니다. 화면을 새로 불러왔습니다.';

type Sent = { method: string; url: string; body: unknown };
type Result = { status: string; settlementId?: number };

function requestedAttendance(body: unknown): 'ATTENDED' | 'NO_SHOW' {
  const isNoShow =
    typeof body === 'object' &&
    body !== null &&
    'attendance' in body &&
    body.attendance === 'NO_SHOW';
  return isNoShow ? 'NO_SHOW' : 'ATTENDED';
}

function attendanceApi({
  application = APPLICATION,
  schedules = [ATTENDED, AUTO_NO_SHOW, TODAY],
  detailStatus = 200,
  result = { status: 'ACCEPTED' },
  failWith,
  holdRefetch = false,
  sent = [],
}: {
  application?: object;
  schedules?: readonly Schedule[];
  detailStatus?: number;
  result?: Result;
  failWith?: Response;
  holdRefetch?: boolean;
  sent?: Sent[];
} = {}): ApiHandler {
  let current = [...schedules];
  let status: string | undefined;
  let schedulesRequested = false;
  return (request) => {
    const { method, url, body } = request;
    if (method === 'GET' && url === '/api/applications/50') {
      if (detailStatus === 404) {
        return Promise.resolve(json(404, { code: 'NOT_FOUND', message: '', fieldErrors: [] }));
      }
      return Promise.resolve(
        json(200, status === undefined ? application : { ...application, status }),
      );
    }
    if (method === 'GET' && url === '/api/applications/50/schedules') {
      sent.push(request);
      if (holdRefetch && schedulesRequested) {
        return new Promise<Response>(() => undefined);
      }
      schedulesRequested = true;
      return Promise.resolve(json(200, current));
    }
    const patch = /^\/api\/schedules\/(\d+)\/attendance$/.exec(url);
    if (method === 'PATCH' && patch !== null) {
      sent.push(request);
      if (failWith !== undefined) {
        return Promise.resolve(failWith);
      }
      const attendance = requestedAttendance(body);
      const target = current.find((item) => item.id === Number(patch[1]));
      if (target === undefined) {
        return undefined;
      }
      const updated: Schedule = {
        ...target,
        attendance,
        checkedBy: 'POSTER',
        checkedAt: '2026-12-12T12:00:00+09:00',
      };
      current = current.map((item) => (item.id === updated.id ? updated : item));
      status = result.status;
      return Promise.resolve(
        json(200, {
          schedule: updated,
          applicationStatus: result.status,
          ...(result.settlementId === undefined ? {} : { settlementId: result.settlementId }),
        }),
      );
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/my/applications/50/attendance') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

function rowOf(cell: HTMLElement): HTMLElement {
  const tableRow = cell.closest('tr');
  if (tableRow === null) {
    throw new Error(`${cell.textContent} 행이 없습니다.`);
  }
  return tableRow;
}

async function row(workDate: string): Promise<HTMLElement> {
  return rowOf(await screen.findByText(workDate));
}

describe('출근 체크 /my/applications/:id/attendance', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('[APP-04] Given ApplicationItem.applicant가 null(내가 작업자), When 렌더, Then 권한 없음 화면이다', async () => {
    const sent: Sent[] = [];
    enter(attendanceApi({ application: { ...APPLICATION, applicant: null }, sent }));

    expect(await screen.findByRole('heading', { name: '접근 권한이 없습니다.' })).toBeVisible();
    expect(sent).toHaveLength(0);
  });

  it('[APP-04] Given 조회 404, When 렌더, Then "지원을 찾을 수 없습니다."와 /my/jobs 링크다', async () => {
    enter(attendanceApi({ detailStatus: 404 }));

    expect(await screen.findByRole('heading', { name: '지원을 찾을 수 없습니다.' })).toBeVisible();
    expect(screen.getByRole('link', { name: '내 공고로' })).toHaveAttribute('href', '/my/jobs');
  });

  it('[APP-04] Given 구인자 조회, When 렌더, Then 상단에 applicant, job.title, status 배지가 보이고 "< 지원자 관리"는 지원자 관리 링크다', async () => {
    enter(attendanceApi());
    const top = within(await screen.findByRole('region', { name: '지원 요약' }));

    expect(top.getByText('최민수')).toBeVisible();
    expect(top.getByText('일반')).toBeVisible();
    expect(top.getByText('★3.8')).toBeVisible();
    expect(top.getByText(JOB.title)).toBeVisible();
    expect(top.getByText('수락')).toBeVisible();
    expect(screen.getByRole('link', { name: '< 지원자 관리' })).toHaveAttribute(
      'href',
      '/my/jobs/101/applicants',
    );
  });

  it('[APP-04] Given ScheduleItem 3건, When 렌더, Then 행마다 workDate와 attendance 배지가 보인다', async () => {
    enter(attendanceApi());

    expect(within(await row('2026-12-10')).getByText('출근')).toBeVisible();
    expect(within(await row('2026-12-11')).getByText('노쇼')).toBeVisible();
    expect(within(await row('2026-12-12')).getByText('미처리')).toBeVisible();
  });

  it('[APP-04] Given 근무 DISPUTED가 든 응답, When 렌더, Then 목록이 뜨고 그 행은 "이의 제기" 배지에 버튼이 없다', async () => {
    const disputed = schedule(604, '2026-12-12', { attendance: 'DISPUTED', checkedBy: 'POSTER' });
    enter(attendanceApi({ schedules: [ATTENDED, disputed] }));

    const disputedRow = within(await row('2026-12-12'));
    expect(disputedRow.getByText('이의 제기')).toBeVisible();
    expect(disputedRow.queryByRole('button')).toBeNull();
    expect(within(await row('2026-12-10')).getByText('출근')).toBeVisible();
  });

  it('[APP-04] (E-01) Given checkedBy SYSTEM, When 렌더, Then "자동 처리" 글자가 보인다', async () => {
    enter(attendanceApi());

    expect(within(await row('2026-12-11')).getByText('자동 처리')).toBeVisible();
    expect(within(await row('2026-12-10')).queryByText('자동 처리')).not.toBeInTheDocument();
  });

  it('[APP-04] (E-01) Given 화면, When 렌더, Then 4.10 안내 행의 첫 문장(자동 출근)이 보인다', async () => {
    enter(attendanceApi());

    expect(
      await screen.findByText(
        '처리하지 않은 근무는 마지막 작업일 3일 뒤 자동으로 출근 처리됩니다.',
      ),
    ).toBeVisible();
  });

  it('[APP-04] Given [출근], When 클릭, Then 확인 모달 없이 PATCH 본문 attendance: ATTENDED를 보내고 응답 schedule로 그 행이 바뀐다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(attendanceApi({ sent }));
    const today = within(await row('2026-12-12'));

    await user.click(today.getByRole('button', { name: '출근' }));

    await waitFor(() =>
      expect(within(rowOf(screen.getByText('2026-12-12'))).getByText('출근')).toBeVisible(),
    );
    expect(await screen.findByText('출근 처리했습니다.')).toBeVisible();
    const patch = sent.find((request) => request.method === 'PATCH');
    expect(patch?.url).toBe('/api/schedules/603/attendance');
    expect(patch?.body).toEqual({ attendance: 'ATTENDED' });
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(
      within(await row('2026-12-12')).queryByRole('button', { name: '출근' }),
    ).not.toBeInTheDocument();
  });

  it('[APP-04] Given 08:59에 연 화면, When 2분이 지나면, Then "09:00부터 노쇼 처리" 비활성이 [노쇼] 활성으로 바뀌고 다시 조회하지 않는다', async () => {
    vi.useRealTimers();
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-12-11T23:59:00Z'));
    const { fetchMock } = enter(attendanceApi({ schedules: [TODAY, schedule(604, '2026-12-13')] }));
    const today = within(await row('2026-12-12'));

    expect(today.getByRole('button', { name: '09:00부터 노쇼 처리' })).toBeDisabled();
    expect(
      within(await row('2026-12-13')).getByRole('button', { name: '작업일 전' }),
    ).toBeDisabled();
    const before = requestsOf(fetchMock);

    act(() => {
      vi.advanceTimersByTime(2 * 60 * 1000);
    });

    expect(within(await row('2026-12-12')).getByRole('button', { name: '노쇼' })).toBeEnabled();
    expect(requestsOf(fetchMock)).toEqual(before);
  });

  it('[APP-04] Given 자정 전에 연 화면, When KST 자정이 지나면, Then 내일 근무의 "작업일 전"이 [출근]으로 바뀐다', async () => {
    vi.useRealTimers();
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-12-12T14:59:00Z'));
    enter(attendanceApi({ schedules: [schedule(604, '2026-12-13')] }));
    const tomorrow = within(await row('2026-12-13'));
    expect(tomorrow.getByRole('button', { name: '작업일 전' })).toBeDisabled();

    act(() => {
      vi.advanceTimersByTime(2 * 60 * 1000);
    });

    expect(within(await row('2026-12-13')).getByRole('button', { name: '출근' })).toBeEnabled();
  });

  it('[APP-04] Given 근무 재조회가 끝나지 않음, When [출근] 성공, Then PATCH 응답의 schedule로 그 행이 바뀐다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(attendanceApi({ holdRefetch: true, sent }));

    await user.click(within(await row('2026-12-12')).getByRole('button', { name: '출근' }));

    await waitFor(() =>
      expect(
        within(rowOf(screen.getByText('2026-12-12'))).queryByRole('button', { name: '출근' }),
      ).not.toBeInTheDocument(),
    );
    expect(within(await row('2026-12-12')).getByText('출근')).toBeVisible();
    expect(sent.filter((request) => request.url.endsWith('/schedules'))).toHaveLength(2);
  });

  it('[APP-04] Given [노쇼], When 클릭, Then 제목 "노쇼로 처리할까요?"와 기본 안내가 열리고 아직 요청하지 않는다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(attendanceApi({ sent }));
    const today = within(await row('2026-12-12'));

    await user.click(today.getByRole('button', { name: '노쇼' }));

    const dialog = within(screen.getByRole('dialog'));
    expect(dialog.getByRole('heading', { name: '노쇼로 처리할까요?' })).toBeVisible();
    expect(
      dialog.getByText(
        '2026-12-12 근무를 노쇼로 처리합니다. 구인자는 노쇼를 되돌릴 수 없고 작업자의 노쇼 횟수에 들어갑니다.',
      ),
    ).toBeVisible();
    expect(sent.some((request) => request.method === 'PATCH')).toBe(false);
  });

  it('[APP-04] Given 노쇼 확인 모달, When [노쇼로 처리], Then 본문 attendance: NO_SHOW를 보낸다. [취소]면 요청하지 않는다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(attendanceApi({ sent }));
    const today = within(await row('2026-12-12'));

    await user.click(today.getByRole('button', { name: '노쇼' }));
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: '취소' }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(sent.some((request) => request.method === 'PATCH')).toBe(false);

    await user.click(today.getByRole('button', { name: '노쇼' }));
    await user.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: '노쇼로 처리' }),
    );

    await waitFor(() => expect(sent.some((request) => request.method === 'PATCH')).toBe(true));
    expect(await screen.findByText('노쇼 처리했습니다.')).toBeVisible();
    const patch = sent.find((request) => request.method === 'PATCH');
    expect(patch?.url).toBe('/api/schedules/603/attendance');
    expect(patch?.body).toEqual({ attendance: 'NO_SHOW' });
  });

  it('[APP-04] Given 응답에 settlementId 있음, When 처리 성공, Then "정산 보기" 링크가 보인다', async () => {
    const user = userEvent.setup();
    enter(attendanceApi({ result: { status: 'COMPLETED', settlementId: 9 } }));
    expect(screen.queryByRole('link', { name: '정산 보기' })).not.toBeInTheDocument();

    await user.click(within(await row('2026-12-12')).getByRole('button', { name: '출근' }));

    expect(await screen.findByRole('link', { name: '정산 보기' })).toHaveAttribute(
      'href',
      '/my/settlements?as=POSTER',
    );
  });

  it('[APP-04] Given 응답에 settlementId 없음, When 처리 성공, Then "정산 보기" 링크가 없다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(attendanceApi({ sent }));

    await user.click(within(await row('2026-12-12')).getByRole('button', { name: '출근' }));

    await waitFor(() => expect(sent.some((request) => request.method === 'PATCH')).toBe(true));
    await waitFor(() =>
      expect(
        within(rowOf(screen.getByText('2026-12-12'))).queryByRole('button', {
          name: '출근',
        }),
      ).not.toBeInTheDocument(),
    );
    expect(screen.queryByRole('link', { name: '정산 보기' })).not.toBeInTheDocument();
  });

  it('[APP-04] Given 응답 applicationStatus COMPLETED, When 처리 성공, Then 상단 status 배지가 근무완료로 바뀐다', async () => {
    const user = userEvent.setup();
    enter(attendanceApi({ result: { status: 'COMPLETED' } }));
    const top = within(await screen.findByRole('region', { name: '지원 요약' }));

    await user.click(within(await row('2026-12-12')).getByRole('button', { name: '출근' }));

    expect(await top.findByText('근무완료')).toBeVisible();
  });

  it('[APP-04] Given 처리가 409 INVALID_STATE, When 클릭, Then 3절 토스트 뒤 근무와 지원을 다시 불러온다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      attendanceApi({
        failWith: json(409, { code: 'INVALID_STATE', message: '', fieldErrors: [] }),
      }),
    );
    await screen.findByRole('region', { name: '지원 요약' });
    const before = requestsOf(fetchMock);

    await user.click(within(await row('2026-12-12')).getByRole('button', { name: '출근' }));

    expect(await screen.findByText(INVALID_STATE)).toBeVisible();
    await waitFor(() => {
      const after = requestsOf(fetchMock);
      const count = (all: string[], request: string) =>
        all.filter((item) => item === request).length;
      expect(count(after, 'GET /api/applications/50/schedules')).toBe(
        count(before, 'GET /api/applications/50/schedules') + 1,
      );
      expect(count(after, 'GET /api/applications/50')).toBe(
        count(before, 'GET /api/applications/50') + 1,
      );
    });
  });
});
