import { act, cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../routes/AppRoutes';
import { json, renderAt, requestsOf, type ApiHandler, queryAnyDialog } from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';

const JOB = {
  id: 101,
  title: '사과 수확 일손 구합니다',
  status: 'OPEN',
  firstWorkDate: '2026-12-10',
  lastWorkDate: '2026-12-14',
  startTime: '08:00',
  restMinutes: 0,
  regionName: '경북',
  dailyWage: 120000,
} satisfies components['schemas']['ApplicationJobSummary'];

const APPLICANT = {
  id: 22,
  name: '최민수',
  phone: '010-0000-0005',
  gradeCode: 'NORMAL',
  avgRating: 3.8,
  completedCount: 5,
  noShowCount90d: 1,
} satisfies components['schemas']['ApplicationApplicantSummary'];

const APPLICATION = {
  workDates: ['2026-12-10', '2026-12-11', '2026-12-12'],
  id: 50,
  status: 'ACCEPTED',
  canceledBy: null,
  appliedAt: '2026-12-02T10:15:00+09:00',
  job: JOB,
  poster: null,
  applicant: APPLICANT,
  reviewable: false,
  myReviewWritten: false,
} satisfies components['schemas']['ApplicationItem'];

type Schedule = components['schemas']['ScheduleItem'];

function schedule(id: number, workDate: string, overrides: Partial<Schedule> = {}): Schedule {
  return {
    id,
    applicationId: 50,
    workDate,
    attendance: 'PENDING',
    checkedBy: null,
    checkedAt: null,
    noShowFrom: `${workDate}T09:00:00+09:00`,
    checkinAvailable: false,
    codeInputAvailable: false,
    disputable: false,
    dispute: null,
    ...overrides,
  };
}

const ATTENDED = schedule(601, '2026-12-10', { attendance: 'ATTENDED', checkedBy: 'POSTER' });
const AUTO_NO_SHOW = schedule(602, '2026-12-11', { attendance: 'NO_SHOW', checkedBy: 'SYSTEM' });
const TODAY = schedule(603, '2026-12-12');

const INVALID_STATE = '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.';

type Sent = { method: string; url: string; body: unknown };
type Result = {
  status: components['schemas']['AttendanceResult']['applicationStatus'];
  settlementId?: components['schemas']['AttendanceResult']['settlementId'];
};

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
  application?: components['schemas']['ApplicationItem'];
  schedules?: readonly Schedule[];
  detailStatus?: number;
  result?: Result;
  failWith?: Response;
  holdRefetch?: boolean;
  sent?: Sent[];
} = {}): ApiHandler {
  let current = [...schedules];
  let status: Result['status'] | undefined;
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

function rowNow(workDate: string): HTMLElement {
  const mark = document.querySelector(`time[datetime="${workDate}"]`);
  const item = mark?.closest('li') ?? null;
  if (item === null) {
    throw new Error(`${workDate} 행이 없습니다.`);
  }
  return item;
}

async function row(workDate: string): Promise<HTMLElement> {
  await screen.findByRole('list', { name: '근무일' });
  return rowNow(workDate);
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

  it('(ID 없음) Given 내 공고의 지원, When 렌더, Then 탭 제목이 "출근 체크 | farmlink"다', async () => {
    enter(attendanceApi({ application: APPLICATION, sent: [] }));

    await row('2026-12-12');
    expect(document.title).toBe('출근 체크 | farmlink');
  });

  it('[APP-04] Given 지원자 관리, When 출근 체크로 이동, Then "출근 체크" 제목에 포커스가 있다', async () => {
    const { router } = enter(attendanceApi());
    await row('2026-12-12');
    await act(() => router.navigate('/my/applications/abc/attendance'));
    await screen.findByRole('heading', { name: '지원을 찾을 수 없어요.' });

    await act(() => router.navigate('/my/applications/50/attendance'));

    expect(await screen.findByRole('heading', { level: 1, name: '출근 체크' })).toHaveFocus();
  });

  it('[APP-04] Given ApplicationItem.applicant가 null(내가 작업자), When 렌더, Then 권한 없음 화면이다', async () => {
    const sent: Sent[] = [];
    enter(attendanceApi({ application: { ...APPLICATION, applicant: null }, sent }));

    expect(await screen.findByRole('heading', { name: '접근 권한이 없어요.' })).toBeVisible();
    expect(sent).toHaveLength(0);
  });

  it('[APP-04] Given 조회 404, When 렌더, Then "지원을 찾을 수 없어요."와 /my/jobs 링크다', async () => {
    enter(attendanceApi({ detailStatus: 404 }));

    expect(await screen.findByRole('heading', { name: '지원을 찾을 수 없어요.' })).toBeVisible();
    expect(screen.getByRole('link', { name: '내 공고로' })).toHaveAttribute('href', '/my/jobs');
  });

  it('[APP-04] Given 구인자 조회, When 렌더, Then 상단에 applicant, job.title, status 배지가 보이고 "< 지원자 관리"는 지원자 관리 링크다', async () => {
    enter(attendanceApi());
    const top = within(await screen.findByRole('region', { name: '지원 요약' }));

    expect(top.getByText('최민수')).toBeVisible();
    expect(top.getByText('일반')).toBeVisible();
    expect(top.getByText('3.8')).toBeVisible();
    expect(top.getByText(JOB.title)).toBeVisible();
    expect(top.getByText('수락')).toBeVisible();
    expect(screen.getByRole('link', { name: '< 지원자 관리' })).toHaveAttribute(
      'href',
      '/my/jobs/101/applicants',
    );
  });

  it('[APP-04] Given 연락처가 있는 작업자와 오늘 근무, When 렌더, Then [전화하기]가 tel: 링크이고 오늘 줄의 제목은 "오늘"이다', async () => {
    enter(attendanceApi());
    const today = within(await row('2026-12-12'));

    expect(screen.getByRole('link', { name: '전화하기' })).toHaveAttribute(
      'href',
      'tel:010-0000-0005',
    );
    expect(today.getByRole('heading', { name: '오늘, 12월 12일 토' })).toBeVisible();
    expect(
      within(rowNow('2026-12-11')).getByRole('heading', { name: '12월 11일 금' }),
    ).toBeVisible();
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
      await screen.findByText('처리하지 않은 근무는 마지막 작업일 3일 뒤 자동으로 출근 처리돼요.'),
    ).toBeVisible();
  });

  it('[APP-04] Given [출근], When 클릭, Then 확인 모달 없이 PATCH 본문 attendance: ATTENDED를 보내고 응답 schedule로 그 행이 바뀐다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(attendanceApi({ sent }));
    const today = within(await row('2026-12-12'));

    await user.click(today.getByRole('button', { name: '출근' }));

    await waitFor(() => expect(within(rowNow('2026-12-12')).getByText('출근')).toBeVisible());
    expect(await screen.findByText('출근 처리했어요')).toBeVisible();
    const patch = sent.find((request) => request.method === 'PATCH');
    expect(patch?.url).toBe('/api/schedules/603/attendance');
    expect(patch?.body).toEqual({ attendance: 'ATTENDED' });
    expect(queryAnyDialog()).not.toBeInTheDocument();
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

    expect(today.getByRole('button', { name: '09:00부터 노쇼 처리' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(within(await row('2026-12-13')).getByText('작업일 전')).toBeVisible();
    const before = requestsOf(fetchMock);

    act(() => {
      vi.advanceTimersByTime(2 * 60 * 1000);
    });

    expect(
      within(await row('2026-12-12')).getByRole('button', { name: '노쇼' }),
    ).not.toHaveAttribute('aria-disabled', 'true');
    expect(requestsOf(fetchMock)).toEqual(before);
  });

  it('[APP-04] Given 자정 전에 연 화면, When KST 자정이 지나면, Then 내일 근무의 "작업일 전"이 [출근]으로 바뀐다', async () => {
    vi.useRealTimers();
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-12-12T14:59:00Z'));
    enter(attendanceApi({ schedules: [schedule(604, '2026-12-13')] }));
    const tomorrow = within(await row('2026-12-13'));
    expect(tomorrow.getByText('작업일 전')).toBeVisible();

    act(() => {
      vi.advanceTimersByTime(2 * 60 * 1000);
    });

    expect(
      within(await row('2026-12-13')).getByRole('button', { name: '출근' }),
    ).not.toHaveAttribute('aria-disabled', 'true');
  });

  it('[APP-04] (E-20) Given 자정 전에 연 화면, When KST 자정이 지나면, Then 어제의 현장 확인 코드가 사라진다', async () => {
    vi.useRealTimers();
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-12-12T14:59:00Z'));
    enter(attendanceApi({ schedules: [schedule(603, '2026-12-12', { checkinCode: '482913' })] }));
    expect(await screen.findByText('482 913')).toBeVisible();

    act(() => {
      vi.advanceTimersByTime(2 * 60 * 1000);
    });

    expect(screen.queryByText('482 913')).not.toBeInTheDocument();
  });

  it('[APP-04] Given 근무 재조회가 끝나지 않음, When [출근] 성공, Then PATCH 응답의 schedule로 그 행이 바뀐다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(attendanceApi({ holdRefetch: true, sent }));

    await user.click(within(await row('2026-12-12')).getByRole('button', { name: '출근' }));

    await waitFor(() =>
      expect(
        within(rowNow('2026-12-12')).queryByRole('button', { name: '출근' }),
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

    const dialog = within(screen.getByRole('alertdialog'));
    expect(dialog.getByRole('heading', { name: '노쇼로 처리할까요?' })).toBeVisible();
    expect(
      dialog.getByText(
        '2026-12-12 근무를 노쇼로 처리해요. 처리한 노쇼는 되돌릴 수 없고 작업자의 노쇼 횟수에 들어가요.',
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
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '취소' }));
    expect(queryAnyDialog()).not.toBeInTheDocument();
    expect(sent.some((request) => request.method === 'PATCH')).toBe(false);

    await user.click(today.getByRole('button', { name: '노쇼' }));
    await user.click(
      within(screen.getByRole('alertdialog')).getByRole('button', { name: '노쇼로 처리' }),
    );

    await waitFor(() => expect(sent.some((request) => request.method === 'PATCH')).toBe(true));
    expect(await screen.findByText('노쇼 처리했어요')).toBeVisible();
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
        within(rowNow('2026-12-12')).queryByRole('button', {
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

  it('[APP-04] (E-20) Given checkinCode 482913인 오늘 근무, When 렌더, Then "오늘 현장 확인 코드" 카드에 "482 913"과 안내 문장이 보인다. checkinCode가 null이면 카드가 없다', async () => {
    enter(
      attendanceApi({
        schedules: [
          schedule(603, '2026-12-12', { checkinCode: '482913' }),
          schedule(604, '2026-12-13', { checkinCode: null }),
        ],
      }),
    );
    const card = within(await screen.findByRole('complementary', { name: '오늘 현장 확인 코드' }));
    expect(card.getByText('482 913')).toBeVisible();
    expect(card.getByText('작업자가 출근을 신고할 때 입력하는 코드예요.')).toBeVisible();

    cleanup();
    enter(attendanceApi({ schedules: [schedule(604, '2026-12-13', { checkinCode: null })] }));
    await row('2026-12-13');
    expect(screen.queryByText(/현장 확인 코드/)).not.toBeInTheDocument();
  });

  it('[APP-04] (E-21) Given checkinAt 08:52인 근무, When [노쇼] 클릭, Then 확인 모달에 "작업자가 08:52에 출근을 신고했어요."로 시작하는 문장이 보인다. checkinAt이 없으면 그 문장이 없다', async () => {
    const user = userEvent.setup();
    enter(
      attendanceApi({
        schedules: [
          schedule(603, '2026-12-12', {
            checkinAt: '2026-12-12T08:52:00+09:00',
            checkinType: 'SELF',
          }),
          schedule(604, '2026-12-11'),
        ],
      }),
    );

    await user.click(within(await row('2026-12-12')).getByRole('button', { name: '노쇼' }));
    expect(
      within(screen.getByRole('alertdialog')).getByText(/작업자가 08:52에 출근을 신고했어요\./),
    ).toBeVisible();
    await user.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '취소' }));

    await user.click(within(await row('2026-12-11')).getByRole('button', { name: '노쇼' }));
    expect(within(screen.getByRole('alertdialog')).queryByText(/출근을 신고했어요/)).toBeNull();
  });

  it('[APP-04] Given attendance DISPUTED, When 렌더, Then "이의 제기" 배지와 "관리자 확인 중"이 보이고 버튼이 없다', async () => {
    enter(
      attendanceApi({
        schedules: [
          schedule(604, '2026-12-12', {
            attendance: 'DISPUTED',
            checkedBy: 'POSTER',
            checkinAt: '2026-12-12T08:52:00+09:00',
            checkinType: 'SELF',
          }),
        ],
      }),
    );

    const disputed = within(await row('2026-12-12'));
    expect(disputed.getByText('이의 제기')).toBeVisible();
    expect(disputed.getByText('관리자 확인 중')).toBeVisible();
    expect(disputed.queryByRole('button')).toBeNull();
  });

  it('[APP-04] Given checkedBy ADMIN, When 렌더, Then "관리자 판정" 글자가 보인다', async () => {
    enter(
      attendanceApi({
        schedules: [schedule(604, '2026-12-11', { attendance: 'ATTENDED', checkedBy: 'ADMIN' })],
      }),
    );

    expect(within(await row('2026-12-11')).getByText('관리자 판정')).toBeVisible();
  });

  it('[APP-04] Given dispute.status ACCEPTED이고 adminComment가 있는 근무, When 렌더, Then "인정" 배지와 그 사유가 보인다', async () => {
    enter(
      attendanceApi({
        schedules: [
          schedule(604, '2026-12-11', {
            attendance: 'ATTENDED',
            checkedBy: 'ADMIN',
            dispute: {
              id: 1,
              reason: '08:40에 출근했습니다.',
              status: 'ACCEPTED',
              adminComment: '출근 기록을 확인했습니다.',
              createdAt: '2026-12-11T10:00:00+09:00',
              processedAt: '2026-12-11T12:00:00+09:00',
            },
          }),
        ],
      }),
    );

    const done = within(await row('2026-12-11'));
    expect(done.getByText('인정')).toBeVisible();
    expect(done.getByText('출근 기록을 확인했습니다.')).toBeVisible();
  });

  it('[APP-04] Given checkinAt 08:40이고 checkinType CODE인 근무, When 렌더, Then "출근 신고 08:40 (현장 확인)"이 보이고 [노쇼]가 없다', async () => {
    enter(
      attendanceApi({
        schedules: [
          schedule(603, '2026-12-12', {
            checkinAt: '2026-12-12T08:40:00+09:00',
            checkinType: 'CODE',
          }),
        ],
      }),
    );

    const today = within(await row('2026-12-12'));
    expect(today.getByText('출근 신고 08:40 (현장 확인)')).toBeVisible();
    expect(today.getByRole('button', { name: '출근' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    );
    expect(today.queryByRole('button', { name: '노쇼' })).toBeNull();
  });

  it('[APP-04] (E-21) Given 화면, When 렌더, Then 4.10 안내 행의 둘째 문장(출근 신고한 날의 노쇼와 이의)이 보인다', async () => {
    enter(attendanceApi());

    expect(
      await screen.findByText(
        '출근을 신고한 날을 노쇼로 처리하면 작업자가 이의를 제기할 수 있어요.',
      ),
    ).toBeVisible();
  });

  it('[APP-04] (E-10) Given 마지막 날 NO_SHOW 처리 응답의 applicationStatus ACCEPTED, When 처리 성공, Then 4.10 성공 후의 이의 기한 안내가 보이고 "정산 보기" 링크는 없다', async () => {
    const user = userEvent.setup();
    vi.setSystemTime(new Date('2026-12-14T03:00:00Z'));
    enter(attendanceApi({ schedules: [schedule(605, '2026-12-14')] }));

    await user.click(within(await row('2026-12-14')).getByRole('button', { name: '노쇼' }));
    await user.click(
      within(screen.getByRole('alertdialog')).getByRole('button', { name: '노쇼로 처리' }),
    );

    expect(
      await screen.findByText(
        '이의 기한(노쇼로 처리한 날 3일 뒤)과 마지막 작업일 3일 뒤가 모두 지나면 정산이 만들어져요.',
      ),
    ).toBeVisible();
    expect(screen.queryByRole('link', { name: '정산 보기' })).not.toBeInTheDocument();
  });

  it('[APP-04] Given 12-13과 12-14가 모두 PENDING, When 12-14 [출근] 후 응답 ACCEPTED, Then 남은 PENDING이 있어 이의 기한 안내가 없다', async () => {
    const user = userEvent.setup();
    vi.setSystemTime(new Date('2026-12-14T03:00:00Z'));
    enter(attendanceApi({ schedules: [schedule(604, '2026-12-13'), schedule(605, '2026-12-14')] }));

    await user.click(within(await row('2026-12-14')).getByRole('button', { name: '출근' }));

    await screen.findByText('출근 처리했어요');
    expect(screen.queryByText(/이의 기한\(노쇼로 처리한 날 3일 뒤\)/)).not.toBeInTheDocument();
  });

  it('[APP-04] (E-10) Given 12-13 PENDING(SELF 신고)과 12-14 ATTENDED, When 12-13 [노쇼] 후 응답 ACCEPTED, Then 이의 기한 안내가 보이고 "정산 보기"는 없다', async () => {
    const user = userEvent.setup();
    vi.setSystemTime(new Date('2026-12-14T03:00:00Z'));
    enter(
      attendanceApi({
        schedules: [
          schedule(604, '2026-12-13', {
            checkinAt: '2026-12-13T08:47:00+09:00',
            checkinType: 'SELF',
          }),
          schedule(605, '2026-12-14', { attendance: 'ATTENDED', checkedBy: 'POSTER' }),
        ],
      }),
    );

    await user.click(within(await row('2026-12-13')).getByRole('button', { name: '노쇼' }));
    await user.click(
      within(screen.getByRole('alertdialog')).getByRole('button', { name: '노쇼로 처리' }),
    );

    expect(
      await screen.findByText(
        '이의 기한(노쇼로 처리한 날 3일 뒤)과 마지막 작업일 3일 뒤가 모두 지나면 정산이 만들어져요.',
      ),
    ).toBeVisible();
    expect(screen.queryByRole('link', { name: '정산 보기' })).not.toBeInTheDocument();
  });

  it('[APP-04] (E-21) Given dispute.status RECEIVED와 DISMISSED인 근무, When 렌더, Then RECEIVED 행은 "접수" 배지 없이 "관리자 확인 중"이고 DISMISSED 행은 "기각" 배지다', async () => {
    const base = {
      id: 1,
      reason: '출근했습니다.',
      adminComment: null,
      createdAt: '2026-12-11T10:00:00+09:00',
      processedAt: null,
    };
    enter(
      attendanceApi({
        schedules: [
          schedule(604, '2026-12-11', {
            attendance: 'DISPUTED',
            checkedBy: 'POSTER',
            dispute: { ...base, status: 'RECEIVED' },
          }),
          schedule(605, '2026-12-10', {
            attendance: 'NO_SHOW',
            checkedBy: 'POSTER',
            dispute: { ...base, id: 2, status: 'DISMISSED' },
          }),
        ],
      }),
    );

    const received = within(await row('2026-12-11'));
    expect(received.getByText('관리자 확인 중')).toBeVisible();
    expect(received.queryByText('접수')).not.toBeInTheDocument();
    expect(within(await row('2026-12-10')).getByText('기각')).toBeVisible();
  });
});

describe('출근 체크 /my/applications/:id/attendance 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-04] Given 받은 근무 날짜, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(attendanceApi());
    await row('2026-12-12');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(2));
    expect(await row('2026-12-12')).toBeVisible();
  });
});
