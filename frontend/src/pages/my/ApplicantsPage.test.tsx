import { onlineManager } from '@tanstack/react-query';
import {
  act,
  type BoundFunctions,
  type queries,
  cleanup,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import userEvent, { type UserEvent } from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { HITSTOP_MS, IMPACT_MS, IMPACT_SCALE } from '../../lib/impact';
import { AppRoutes } from '../../routes/AppRoutes';
import {
  controlClock,
  pulsedElement,
  pulses,
  restoreMotion,
  sets,
  stubMotion,
} from '../../testing/impact';
import { REPORT_CONTENT, withReportApi, type SentReport } from '../../testing/reports';
import { stubScreen } from '../../testing/media';
import { hasQuery, json, renderAt, requestsOf, type ApiHandler } from '../../testing/session';
import { failRefetch, refetchNotices } from '../../testing/refetch';
import type { components } from '../../api/schema';
import type { ErrorCode } from '../../api/apiError';
import type { FieldError } from '../../api/apiError';
import { jobDetailOf, applicationOf } from '../../testing/fixtures';

vi.mock('@astryxdesign/core/hooks', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@astryxdesign/core/hooks')>();
  const { useImpactAnimator } = await import('../../testing/impact');
  return { ...actual, useAnimator: useImpactAnimator };
});

const MY_ID = 1;

const DETAIL = {
  ...jobDetailOf(),
  id: 101,
  title: '사과 수확 일손 구합니다',
  regionCode: '47',
  regionName: '경북',
  cropCode: 'FRUIT',
  cropName: '과수',
  workTypeCode: 'HARVEST',
  workTypeName: '수확',
  firstWorkDate: '2099-12-10',
  lastWorkDate: '2099-12-15',
  workDayCount: 3,
  dailyWage: 120000,
  headcount: 3,
  remainingHeadcount: 2,
  status: 'OPEN',
  posterId: MY_ID,
  posterName: '김농부',
  posterGradeCode: 'GOOD',
  posterAvgRating: 4.6,
  thumbnailFileId: null,
  createdAt: '2099-12-01T09:40:00+09:00',
  editable: null,
  deletable: null,
  address: '경북 영주시 풍기읍 사과로 1',
  startTime: '08:00',
  description: null,
  workDates: ['2099-12-10', '2099-12-12', '2099-12-15'],
  dateSlots: [
    { workDate: '2099-12-10', acceptedCount: 2, remaining: 1 },
    { workDate: '2099-12-12', acceptedCount: 3, remaining: 0 },
    { workDate: '2099-12-15', acceptedCount: 0, remaining: 3 },
  ],
  files: [],
  poster: { id: MY_ID, name: '김농부', gradeCode: 'GOOD', avgRating: 4.6, completedCount: 12 },
  cancelReason: null,
  myApplication: null,
  hasActiveApplications: true,
} satisfies components['schemas']['JobDetail'];

const JOB_REF = {
  id: 101,
  title: DETAIL.title,
  status: 'OPEN',
  firstWorkDate: DETAIL.firstWorkDate,
  lastWorkDate: DETAIL.lastWorkDate,
  startTime: '08:00',
  restMinutes: 0,
  regionName: '경북',
  dailyWage: DETAIL.dailyWage,
} satisfies components['schemas']['ApplicationJobSummary'];

const APPLIED = {
  id: 30,
  status: 'APPLIED',
  canceledBy: null,
  appliedAt: '2099-12-02T10:15:00+09:00',
  workDates: ['2099-12-10', '2099-12-15'],
  job: JOB_REF,
  poster: null,
  applicant: {
    id: 21,
    name: '이영희',
    phone: null,
    gradeCode: 'GOOD',
    avgRating: 4.7,
    completedCount: 15,
    noShowCount90d: 0,
  },
  reviewable: false,
  myReviewWritten: false,
} satisfies components['schemas']['ApplicationItem'];

const ACCEPTED = {
  ...APPLIED,
  id: 31,
  status: 'ACCEPTED',
  appliedAt: '2099-12-03T08:05:00+09:00',
  applicant: {
    id: 22,
    name: '최민수',
    phone: '010-0000-0005',
    gradeCode: 'NORMAL',
    avgRating: null,
    completedCount: 5,
    noShowCount90d: 1,
  },
} satisfies components['schemas']['ApplicationItem'];

const MESSAGES = {
  HEADCOUNT_FULL: '모집 인원이 마감됐어요',
  SCHEDULE_CONFLICT: '이미 수락된 다른 근무와 날짜가 겹쳐요',
  INVALID_STATE: '현재 상태에서는 처리할 수 없어요. 화면을 새로 불러왔어요.',
  CONFLICT_RETRY: '다른 요청과 겹쳐 처리하지 못했어요. 잠시 후 다시 시도해 주세요.',
  NOT_FOUND: '요청한 내용을 찾을 수 없어요',
} as const;

const REASON_MESSAGE = '사유는 2~500자로 입력하세요.';
const SERVER_REASON = '서버가 거절한 사유입니다.';
const INVALID_INPUT = '입력값을 확인해 주세요.';
const CONTACT_NOTICE = '수락한 작업자의 연락처는 정산이 끝날 때까지 보여요.';

type Answer = () => Response;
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

function failure(status: number, code: ErrorCode, fieldErrors: readonly FieldError[] = []): Answer {
  return () => json(status, { code, message: '', fieldErrors });
}

function applicantsApi({
  detail = DETAIL,
  applicants = [APPLIED, ACCEPTED],
  accept = () => json(200, { ...APPLIED, status: 'ACCEPTED' }),
  reject = () => json(200, { ...APPLIED, status: 'REJECTED' }),
  cancel = () => json(200, { ...ACCEPTED, status: 'CANCELED' }),
  sent = [],
}: {
  detail?: components['schemas']['JobDetail'];
  applicants?: readonly components['schemas']['ApplicationItem'][];
  accept?: Answer;
  reject?: Answer;
  cancel?: Answer;
  sent?: Sent[];
} = {}): ApiHandler {
  return (request) => {
    const { method, url } = request;
    if (method === 'GET' && url === '/api/jobs/101') {
      return Promise.resolve(json(200, detail));
    }
    if (method === 'GET' && hasQuery(url, '/api/jobs/101/applications')) {
      sent.push(request);
      return Promise.resolve(json(200, page(applicants)));
    }
    if (method === 'POST' && url === '/api/applications/30/accept') {
      sent.push(request);
      return Promise.resolve(accept());
    }
    if (method === 'POST' && url === '/api/applications/30/reject') {
      sent.push(request);
      return Promise.resolve(reject());
    }
    if (method === 'POST' && url === '/api/applications/31/cancel') {
      sent.push(request);
      return Promise.resolve(cancel());
    }
    return undefined;
  };
}

function enter(handle: ApiHandler, path = '/my/jobs/101/applicants') {
  return renderAt({ path, session: 'USER', routes: <AppRoutes />, handle });
}

type FetchMock = Parameters<typeof requestsOf>[0];

function count(fetchMock: FetchMock, matches: (request: string) => boolean): number {
  return requestsOf(fetchMock).filter(matches).length;
}

function listRequests(fetchMock: FetchMock): number {
  return count(fetchMock, (request) => request.startsWith('GET /api/jobs/101/applications?'));
}

function detailRequests(fetchMock: FetchMock): number {
  return count(fetchMock, (request) => request === 'GET /api/jobs/101');
}

async function row(name: string): Promise<HTMLElement> {
  const link = await screen.findByRole('link', { name });
  const item = link.closest('li');
  if (item === null) {
    throw new Error(`${name} 행이 없습니다.`);
  }
  return item;
}

async function confirmAccept(): Promise<void> {
  const user = userEvent.setup();
  const cells = within(await row('이영희'));
  await user.click(cells.getByRole('button', { name: '수락' }));
  const dialog = within(screen.getByRole('alertdialog'));
  await user.click(dialog.getByRole('button', { name: '수락' }));
}

describe('지원자 관리 /my/jobs/:id/applicants 표시', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  it('[APP-02] Given dateSlots가 2/3, 3/3, 0/3, When 렌더, Then 상단에 title, status 배지, 지역·시간·급여가 있고 날짜 버튼에 수락 현황이 작업일 순서로 보인다', async () => {
    enter(applicantsApi());

    const heading = await screen.findByRole('heading', { name: DETAIL.title });
    const top = within(screen.getByRole('region', { name: '공고 요약' }));

    expect(heading).toBeVisible();
    expect(top.getByText('모집중')).toBeVisible();
    expect(top.getByText('경북, 08:00 시작, 일당 120,000원')).toBeVisible();
    expect(screen.getByRole('heading', { level: 1, name: '지원자 관리' })).toBeVisible();
    const days = within(screen.getByRole('group', { name: '작업일' }));
    expect(days.getAllByRole('button').map((button) => button.textContent)).toEqual([
      '전체3일',
      '12/10 목2 / 3명',
      '12/12 토3 / 3명',
      '12/15 화0 / 3명',
    ]);
  });

  it('[APP-02] Given ACCEPTED 행이 마감한 날짜를 가짐, When 렌더, Then 그 날짜에 "(마감)"이 붙지 않는다', async () => {
    enter(
      applicantsApi({ applicants: [{ ...ACCEPTED, workDates: ['2099-12-10', '2099-12-12'] }] }),
    );
    const cells = within(await row('최민수'));

    expect(cells.getByText('12/10, 12/12')).toBeVisible();
    expect(cells.queryByText(/마감/)).not.toBeInTheDocument();
  });

  it('[APP-02] Given APPLIED 지원 둘 중 하나는 마감한 날짜를 고름, When 렌더, Then 그 행의 날짜 옆에 "마감"이 있고 [수락]이 비활성이며 "마감한 날짜가 있어요."가 보이고 다른 행의 [수락]은 활성이다', async () => {
    const full = {
      ...APPLIED,
      id: 33,
      workDates: ['2099-12-10', '2099-12-12'],
      applicant: { ...APPLIED.applicant, id: 23, name: '정수진' },
    } satisfies components['schemas']['ApplicationItem'];
    enter(applicantsApi({ applicants: [APPLIED, full] }));
    const open = within(await row('이영희'));
    const closed = within(await row('정수진'));

    expect(open.getByText('12/10, 12/15')).toBeVisible();
    expect(open.getByRole('button', { name: '수락' })).not.toHaveAttribute('aria-disabled', 'true');
    expect(open.queryByText('마감한 날짜가 있어요.')).not.toBeInTheDocument();
    expect(closed.getByText('12/10, 12/12 (마감)')).toBeVisible();
    expect(closed.getByRole('button', { name: '수락' })).toHaveAttribute('aria-disabled', 'true');
    expect(closed.getByText('마감한 날짜가 있어요.')).toBeVisible();
  });

  it('[APP-02] Given poster.id가 내 id가 아님, When 렌더, Then 권한 없음 화면이다', async () => {
    const { fetchMock } = enter(
      applicantsApi({ detail: { ...DETAIL, posterId: 12, poster: { ...DETAIL.poster, id: 12 } } }),
    );

    expect(await screen.findByRole('heading', { name: '접근 권한이 없어요.' })).toBeVisible();
    expect(listRequests(fetchMock)).toBe(0);
  });

  it('[GRD-07] Given ApplicationItem 목록, When 렌더, Then 행에 applicant.name(/members/:id 링크), gradeCode 배지, avgRating, completedCount, status 배지, appliedAt이 보이고 노쇼는 1번부터 보인다', async () => {
    enter(applicantsApi());
    const cells = within(await row('이영희'));

    expect(cells.getByRole('link', { name: '이영희' })).toHaveAttribute('href', '/members/21');
    expect(cells.getByText('우수')).toBeVisible();
    expect(cells.getByText('4.7')).toBeVisible();
    expect(cells.getByText('15번 일함')).toBeVisible();
    expect(cells.queryByText(/노쇼/)).not.toBeInTheDocument();
    expect(cells.getByText('신청')).toBeVisible();
    expect(cells.getByText('12월 2일 10:15 지원')).toBeVisible();
    expect(within(await row('최민수')).getByText('노쇼 1번')).toBeVisible();
  });

  it('[APP-07] Given 지원자 목록에 APPLIED 지원(responseDeadline 2026-05-04)과 ACCEPTED 지원, When 목록을 그림, Then APPLIED 행에만 "5월 4일까지 답해 주세요"가 보인다', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-05-02T03:00:00Z'));
    enter(
      applicantsApi({ applicants: [{ ...APPLIED, responseDeadline: '2026-05-04' }, ACCEPTED] }),
    );
    const applied = within(await row('이영희'));
    const accepted = within(await row('최민수'));

    expect(applied.getByText('5월 4일까지 답해 주세요')).toBeVisible();
    expect(accepted.queryByText(/답해 주세요/)).not.toBeInTheDocument();
  });

  it('[GRD-07] Given applicant.avgRating null, When 렌더, Then 그 행에 평점이 없다', async () => {
    enter(applicantsApi());
    const cells = within(await row('최민수'));

    expect(cells.getByText('5번 일함')).toBeVisible();
    expect(cells.queryByText(/평점/)).not.toBeInTheDocument();
    expect(within(await row('이영희')).getByText(/평점/)).toBeInTheDocument();
  });

  it('[APP-02] Given status ACCEPTED 행, When 렌더, Then [출근 체크]는 /my/applications/:id/attendance 링크다', async () => {
    enter(applicantsApi());
    const cells = within(await row('최민수'));

    expect(cells.getByRole('link', { name: '출근 체크' })).toHaveAttribute(
      'href',
      '/my/applications/31/attendance',
    );
  });

  it('[APP-02] Given reviewable true, When 렌더, Then [평가] 링크다. myReviewWritten true면 "평가 완료" 글자다', async () => {
    enter(
      applicantsApi({
        applicants: [
          { ...ACCEPTED, status: 'COMPLETED', reviewable: true },
          {
            ...APPLIED,
            id: 32,
            status: 'COMPLETED',
            applicant: { ...APPLIED.applicant, id: 23, name: '정수진' },
            myReviewWritten: true,
          },
        ],
      }),
    );
    const reviewable = within(await row('최민수'));
    const written = within(await row('정수진'));

    expect(reviewable.getByRole('link', { name: '평가' })).toHaveAttribute(
      'href',
      '/applications/31/review',
    );
    expect(written.getByText('평가 완료')).toBeVisible();
    expect(written.queryByRole('link', { name: '평가' })).not.toBeInTheDocument();
  });

  it('[APP-02] Given 지원자 0명, When 렌더, Then "아직 지원자가 없어요."다', async () => {
    enter(applicantsApi({ applicants: [] }));

    expect(await screen.findByText('아직 지원자가 없어요.')).toBeVisible();
  });

  it('[APP-02] Given URL status=REJECTED이고 0명, When 렌더, Then "조건에 맞는 지원자가 없어요."다', async () => {
    enter(applicantsApi({ applicants: [] }), '/my/jobs/101/applicants?status=REJECTED');

    expect(await screen.findByText('조건에 맞는 지원자가 없어요.')).toBeVisible();
    expect(screen.queryByText('아직 지원자가 없어요.')).not.toBeInTheDocument();
  });

  it('[APP-02] Given URL status=APPLIED, When 렌더, Then GET /api/jobs/{id}/applications에 status=APPLIED를 보낸다', async () => {
    const sent: Sent[] = [];
    enter(applicantsApi({ sent }), '/my/jobs/101/applicants?status=APPLIED');
    await row('이영희');

    const query = new URLSearchParams(sent[0]?.url.split('?')[1]);
    expect(query.get('status')).toBe('APPLIED');
    expect(query.get('page')).toBe('0');
  });
});

describe('지원자 관리 /my/jobs/:id/applicants 날짜', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  const SLOTS = [
    { workDate: '2099-12-10', acceptedCount: 2, remaining: 1, pendingCount: 3 },
    { workDate: '2099-12-12', acceptedCount: 3, remaining: 0, pendingCount: 0 },
    { workDate: '2099-12-15', acceptedCount: 0, remaining: 3, pendingCount: 1 },
  ];
  const named = (id: number, name: string, workDates: string[]) => ({
    ...APPLIED,
    id,
    workDates,
    applicant: { ...APPLIED.applicant, id: 100 + id, name },
  });
  const PEOPLE = [
    named(1, '이일손', ['2099-12-10', '2099-12-15']),
    named(2, '오미영', ['2099-12-10']),
    named(3, '장태식', ['2099-12-10']),
    named(4, '정수진', ['2099-12-12']),
  ];

  function dayApi(sent: Sent[]): ApiHandler {
    const base = applicantsApi({ detail: { ...DETAIL, dateSlots: SLOTS } });
    return (request) => {
      if (request.method === 'GET' && hasQuery(request.url, '/api/jobs/101/applications')) {
        sent.push(request);
        const workDate = new URLSearchParams(request.url.split('?')[1]).get('workDate');
        return Promise.resolve(
          json(
            200,
            page(PEOPLE.filter((item) => workDate === null || item.workDates.includes(workDate))),
          ),
        );
      }
      return base(request);
    };
  }

  it('[APP-02] Given 12월 10일에 답할 지원 3건, When 그 날짜를 누름, Then 그날을 고른 지원자만 보이고 [전체]를 누르면 돌아온다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { visited } = enter(dayApi(sent), '/my/jobs/101/applicants?page=2');
    await row('정수진');
    const day = screen.getByRole('button', {
      name: '12월 10일 목요일, 3명 중 2명 수락, 답할 지원 3건',
    });
    expect(day).toHaveTextContent('답할 지원 3');

    await user.click(day);

    await waitFor(() => expect(screen.queryByRole('link', { name: '정수진' })).toBeNull());
    expect(visited.at(-1)).toBe('/my/jobs/101/applicants?workDate=2099-12-10');
    expect(day).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('heading', { name: '12월 10일, 1명 더 필요해요' })).toBeVisible();
    for (const name of ['이일손', '오미영', '장태식']) {
      expect(screen.getByRole('link', { name })).toBeVisible();
    }
    const query = new URLSearchParams(sent.at(-1)?.url.split('?')[1]);
    expect(query.get('workDate')).toBe('2099-12-10');
    expect(query.get('page')).toBe('0');

    await user.click(screen.getByRole('button', { name: /^전체/ }));

    expect(await screen.findByRole('link', { name: '정수진' })).toBeVisible();
    expect(visited.at(-1)).toBe('/my/jobs/101/applicants');
  });

  it('[APP-02] Given 자리가 다 찬 날짜, When 그 날짜로 엶, Then "다 찼어요"가 보인다', async () => {
    enter(dayApi([]), '/my/jobs/101/applicants?workDate=2099-12-12');
    await row('정수진');

    expect(screen.getByRole('heading', { name: '12월 12일, 다 찼어요' })).toBeVisible();
    expect(screen.queryByRole('link', { name: '이일손' })).not.toBeInTheDocument();
  });

  it('[APP-02] Given 작업일이 아닌 날짜가 든 URL, When 엶, Then 날짜를 빼고 조회하고 모든 작업일이 보인다', async () => {
    const sent: Sent[] = [];
    enter(dayApi(sent), '/my/jobs/101/applicants?workDate=2099-12-11');
    await row('정수진');

    expect(screen.getByRole('heading', { name: '모든 작업일' })).toBeVisible();
    expect(screen.getByRole('button', { name: /^전체/ })).toHaveAttribute('aria-pressed', 'true');
    expect(new URLSearchParams(sent.at(-1)?.url.split('?')[1]).has('workDate')).toBe(false);
  });
});

describe('지원자 관리 /my/jobs/:id/applicants 정렬', () => {
  const NOTICE = '최근 90일 노쇼가 적은 순, 완료가 많은 순, 지원이 빠른 순으로 보여요.';

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  function queryOf(sent: Sent[], index: number): URLSearchParams {
    return new URLSearchParams(sent[index]?.url.split('?')[1]);
  }

  it('[APP-08] Given 지원자 관리 화면, When "정렬"에서 신뢰도순을 고름, Then API는 sort=reliability와 page 0으로 불리고 URL이 ?sort=reliability가 되며 안내가 보인다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { visited } = enter(applicantsApi({ sent }));
    await row('이영희');
    expect(screen.queryByText(NOTICE)).not.toBeInTheDocument();

    await user.click(screen.getByRole('combobox', { name: '정렬' }));
    await user.click(await screen.findByRole('option', { name: '신뢰도순' }));

    await waitFor(() => expect(visited).toContain('/my/jobs/101/applicants?sort=reliability'));
    await waitFor(() => expect(queryOf(sent, sent.length - 1).get('sort')).toBe('reliability'));
    expect(queryOf(sent, sent.length - 1).get('page')).toBe('0');
    expect(screen.getByText(NOTICE)).toBeVisible();
  });

  it('(ID 없음) Given ?status=APPLIED&sort=reliability&page=2의 지원자 탭, When 선택된 [지원자]를 다시 누름, Then URL이 바뀌지 않고 목록을 다시 부르지 않는다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { visited } = enter(
      applicantsApi({ sent }),
      '/my/jobs/101/applicants?status=APPLIED&sort=reliability&page=2',
    );
    await row('이영희');
    const before = [sent.length, visited.length];

    await user.click(screen.getByRole('button', { name: '지원자' }));

    expect([sent.length, visited.length]).toEqual(before);
  });

  it('[APP-08] Given ?status=APPLIED&sort=reliability&page=2, When 정렬을 지원순으로 바꿈, Then URL에서 sort가 사라지고 status는 남으며 API는 page 0으로 불린다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const { visited } = enter(
      applicantsApi({ sent }),
      '/my/jobs/101/applicants?status=APPLIED&sort=reliability&page=2',
    );
    await row('이영희');
    expect(queryOf(sent, 0).get('page')).toBe('1');

    await user.click(screen.getByRole('combobox', { name: '정렬' }));
    await user.click(await screen.findByRole('option', { name: '지원순' }));

    await waitFor(() => expect(visited).toContain('/my/jobs/101/applicants?status=APPLIED'));
    await waitFor(() => expect(queryOf(sent, sent.length - 1).get('page')).toBe('0'));
    expect(queryOf(sent, sent.length - 1).has('sort')).toBe(false);
    expect(queryOf(sent, sent.length - 1).get('status')).toBe('APPLIED');
  });

  it('[APP-08] Given URL이 ?sort=abc, When 화면을 엶, Then 정렬 선택은 지원순이고 API에 sort가 가지 않는다', async () => {
    const sent: Sent[] = [];
    enter(applicantsApi({ sent }), '/my/jobs/101/applicants?sort=abc');
    await row('이영희');

    expect(screen.getByRole('combobox', { name: '정렬' })).toHaveTextContent('지원순');
    expect(queryOf(sent, 0).has('sort')).toBe(false);
    expect(screen.queryByText(NOTICE)).not.toBeInTheDocument();
  });

  it('[APP-08] Given 서버가 준 순서 C, B, A, When 목록을 그림, Then 행 순서가 C, B, A 그대로다', async () => {
    const named = (id: number, name: string) => ({
      ...APPLIED,
      id,
      applicant: { ...APPLIED.applicant, id: 100 + id, name },
    });
    enter(
      applicantsApi({ applicants: [named(3, '씨'), named(2, '비'), named(1, '에이')] }),
      '/my/jobs/101/applicants?sort=reliability',
    );
    await row('씨');

    const links = screen
      .getAllByRole('link')
      .map((link) => link.textContent)
      .filter((text) => ['씨', '비', '에이'].includes(text ?? ''));
    expect(links).toEqual(['씨', '비', '에이']);
  });
});

describe('지원자 관리 /my/jobs/:id/applicants 연락처', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-06] Given applicant.phone이 있는 행, When 렌더, Then 그 번호가 tel: 링크로 보인다', async () => {
    enter(applicantsApi());
    const cells = within(await row('최민수'));

    expect(cells.getByRole('link', { name: '010-0000-0005' })).toHaveAttribute(
      'href',
      'tel:010-0000-0005',
    );
  });

  it('[APP-06] Given 지원자 목록, When 렌더, Then 목록 아래에 4.9의 연락처 안내 문구가 보인다', async () => {
    enter(applicantsApi());
    await row('이영희');

    expect(screen.getByText(CONTACT_NOTICE)).toBeVisible();
  });
});

describe('지원자 관리 /my/jobs/:id/applicants 수락', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-02] Given [수락], When 클릭, Then 확인 모달에 "{applicant.name}님을 수락해요. {지원이 고른 날짜} 근무가 확정돼요. 근로계약서는 일을 시작하기 전에 두 분이 직접 작성해 주세요."가 보이고 확인해야 POST /api/applications/{id}/accept를 보낸다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(applicantsApi());
    const cells = within(await row('이영희'));

    await user.click(cells.getByRole('button', { name: '수락' }));
    const dialog = screen.getByRole('alertdialog');

    expect(dialog).toHaveAccessibleDescription(
      '이영희님을 수락해요. 12/10, 12/15 근무가 확정돼요. 근로계약서는 일을 시작하기 전에 두 분이 직접 작성해 주세요.',
    );
    expect(requestsOf(fetchMock)).not.toContain('POST /api/applications/30/accept');

    await user.click(within(dialog).getByRole('button', { name: '수락' }));

    await waitFor(() =>
      expect(requestsOf(fetchMock)).toContain('POST /api/applications/30/accept'),
    );
  });

  it('[APP-02] Given 수락 성공, When 확인, Then 토스트 "수락했어요" 뒤 지원자 목록과 상단 JobDetail이 새로고침된다', async () => {
    const { fetchMock } = enter(applicantsApi());

    await confirmAccept();

    expect(await screen.findByText('수락했어요')).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    expect(detailRequests(fetchMock)).toBe(2);
  });

  it.each(['HEADCOUNT_FULL', 'INVALID_STATE'] as const)(
    '[APP-02] Given 수락이 409 %s, When 확인, Then 3절 문구 토스트 뒤 목록과 상단이 새로고침된다',
    async (code) => {
      const { fetchMock } = enter(applicantsApi({ accept: failure(409, code) }));

      await confirmAccept();

      expect(await screen.findByText(MESSAGES[code])).toBeVisible();
      await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
      expect(detailRequests(fetchMock)).toBe(2);
    },
  );

  it('[APP-02] Given 연결이 끊긴 화면, When 수락을 확인하고 다시 연결됨, Then 바로 실패 토스트가 뜨고 모달이 닫히며 수락 요청은 다시 나가지 않는다', async () => {
    const answers = applicantsApi();
    const { fetchMock } = enter((request) =>
      onlineManager.isOnline() ? answers(request) : Promise.reject(new TypeError('offline')),
    );
    const acceptRequests = () =>
      count(fetchMock, (request) => request === 'POST /api/applications/30/accept');
    await row('이영희');
    try {
      act(() => onlineManager.setOnline(false));
      await confirmAccept();

      expect(await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')).toBeVisible();
      await waitFor(() => expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument());

      const sent = acceptRequests();
      const listed = listRequests(fetchMock);
      act(() => onlineManager.setOnline(true));
      await waitFor(() => expect(listRequests(fetchMock)).toBeGreaterThan(listed));
      expect(acceptRequests()).toBe(sent);
    } finally {
      act(() => onlineManager.setOnline(true));
    }
  });

  it('[APP-03] Given 수락이 409 SCHEDULE_CONFLICT, When 확인, Then 3절 SCHEDULE_CONFLICT 문구 토스트가 그 작업자의 일정 중복으로 보인다', async () => {
    enter(applicantsApi({ accept: failure(409, 'SCHEDULE_CONFLICT') }));

    await confirmAccept();

    expect(await screen.findByText(MESSAGES.SCHEDULE_CONFLICT)).toBeVisible();
  });

  it('[APP-02] Given 수락이 409 CONFLICT_RETRY, When 확인, Then 3절 CONFLICT_RETRY 문구 토스트 뒤 새로고침되고 자동으로 다시 보내지 않는다 (accept 요청 1회)', async () => {
    const { fetchMock } = enter(applicantsApi({ accept: failure(409, 'CONFLICT_RETRY') }));

    await confirmAccept();

    expect(await screen.findByText(MESSAGES.CONFLICT_RETRY)).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    expect(count(fetchMock, (request) => request === 'POST /api/applications/30/accept')).toBe(1);
  });

  it('[APP-02] Given 수락이 404 NOT_FOUND, When 확인, Then 3절 토스트 뒤 목록이 새로고침된다', async () => {
    const { fetchMock } = enter(applicantsApi({ accept: failure(404, 'NOT_FOUND') }));

    await confirmAccept();

    expect(await screen.findByText(MESSAGES.NOT_FOUND)).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
  });
});

describe('지원자 관리 /my/jobs/:id/applicants 거절·취소', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  async function openReject(): Promise<HTMLElement> {
    const user = userEvent.setup();
    const cells = within(await row('이영희'));
    await user.click(cells.getByRole('button', { name: '거절' }));
    return screen.getByRole('dialog', { name: '지원을 거절할까요?' });
  }

  it('[APP-02] Given 모든 요청이 네트워크 오류, When 사유를 넣고 [거절], Then 목록이 [다시 시도]로 바뀌어도 모달과 입력한 사유가 그대로다', async () => {
    const user = userEvent.setup();
    let offline = false;
    const online = applicantsApi();
    enter((request) =>
      offline && request.url !== '/api/members/me'
        ? Promise.reject(new TypeError('Failed to fetch'))
        : online(request),
    );
    const dialog = within(await openReject());

    await user.type(dialog.getByLabelText('거절 사유'), '자리가 찼어요');
    offline = true;
    await user.click(dialog.getByRole('button', { name: '거절' }));

    await waitFor(
      () => expect(screen.getAllByRole('button', { name: '다시 시도' })).toHaveLength(2),
      { timeout: 4000 },
    );
    expect(screen.getByRole('dialog', { name: '지원을 거절할까요?' })).toBeVisible();
    expect(screen.getByLabelText('거절 사유')).toHaveValue('자리가 찼어요');
  });

  it('[APP-02] Given [거절], When 사유 없이 확인, Then POST /api/applications/{id}/reject 본문에 reason이 없다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(applicantsApi({ sent }));
    const dialog = within(await openReject());

    await user.click(dialog.getByRole('button', { name: '거절' }));

    await screen.findByText('거절했어요');
    const reject = sent.find((request) => request.url.endsWith('/reject'));
    expect(reject?.body).toBeUndefined();
  });

  it('[APP-02] Given [거절], When 사유를 넣고 확인, Then 본문에 reason이 담기고 길이가 PRD 6절 밖이면 요청하지 않고 5절 문구다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    enter(applicantsApi({ sent }));
    const dialog = within(await openReject());
    const reason = dialog.getByLabelText('거절 사유');

    await user.type(reason, '가');
    await user.click(dialog.getByRole('button', { name: '거절' }));

    expect(dialog.getByText(REASON_MESSAGE)).toBeVisible();
    expect(sent.some((request) => request.url.endsWith('/reject'))).toBe(false);

    await user.type(reason, '나다');
    await user.click(dialog.getByRole('button', { name: '거절' }));

    await screen.findByText('거절했어요');
    const reject = sent.find((request) => request.url.endsWith('/reject'));
    expect(reject?.body).toEqual({ reason: '가나다' });
  });

  it('[APP-02] Given 거절 성공, When 확인, Then 토스트 "거절했어요" 뒤 목록과 상단 새로고침이다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(applicantsApi());
    const dialog = within(await openReject());

    await user.click(dialog.getByRole('button', { name: '거절' }));

    expect(await screen.findByText('거절했어요')).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    expect(detailRequests(fetchMock)).toBe(2);
  });

  it('[APP-02] Given ACCEPTED [취소], When 사유 선택 모달에서 확인, Then POST /api/applications/{id}/cancel 뒤 토스트와 새로고침이다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(applicantsApi());
    const cells = within(await row('최민수'));

    await user.click(cells.getByRole('button', { name: '취소' }));
    const dialog = within(screen.getByRole('dialog', { name: '수락을 취소할까요?' }));
    expect(dialog.getByLabelText('취소 사유')).toBeVisible();
    await user.click(dialog.getByRole('button', { name: '수락 취소' }));

    expect(await screen.findByText('지원을 취소했어요')).toBeVisible();
    expect(requestsOf(fetchMock)).toContain('POST /api/applications/31/cancel');
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    expect(detailRequests(fetchMock)).toBe(2);
  });

  it('[APP-05] Given ACCEPTED [수락 취소] 성공, When 응답, Then 지원자 목록과 상단 수락 현황이 다시 요청되고 새 응답의 ACCEPTED 행이 보인다', async () => {
    const user = userEvent.setup();
    const sent: Sent[] = [];
    const before = applicantsApi({ sent });
    const after = applicantsApi({
      sent,
      detail: {
        ...DETAIL,
        dateSlots: [
          { workDate: '2099-12-10', acceptedCount: 3, remaining: 0 },
          { workDate: '2099-12-12', acceptedCount: 3, remaining: 0 },
          { workDate: '2099-12-15', acceptedCount: 0, remaining: 3 },
        ],
      },
      applicants: [
        {
          ...APPLIED,
          status: 'ACCEPTED',
          applicant: { ...APPLIED.applicant, phone: '010-0000-0006' },
        },
      ],
    });
    let canceled = false;
    const { fetchMock } = enter((request) => {
      if (request.method === 'POST' && request.url === '/api/applications/31/cancel') {
        canceled = true;
      }
      return (canceled ? after : before)(request);
    });
    const cells = within(await row('최민수'));

    await user.click(cells.getByRole('button', { name: '취소' }));
    const dialog = within(screen.getByRole('dialog', { name: '수락을 취소할까요?' }));
    await user.click(dialog.getByRole('button', { name: '수락 취소' }));

    const promoted = within(await row('이영희'));
    expect(promoted.getByRole('link', { name: '출근 체크' })).toBeVisible();
    expect(listRequests(fetchMock)).toBe(2);
    expect(detailRequests(fetchMock)).toBe(2);
    expect(screen.getByRole('button', { name: '12월 10일 목요일, 3명 중 3명 수락' })).toBeVisible();
  });

  it('[APP-02] Given [거절] 모달에서 사유를 넣고 확인, When 400 INVALID_INPUT(fieldErrors field reason), Then 모달이 열린 채 사유가 남고 입력 아래에 서버 메시지가 보인다', async () => {
    const user = userEvent.setup();
    const { fetchMock } = enter(
      applicantsApi({
        reject: failure(400, 'INVALID_INPUT', [{ field: 'reason', message: SERVER_REASON }]),
      }),
    );
    const dialog = await openReject();
    const reason = within(dialog).getByLabelText('거절 사유');

    await user.type(reason, '일정이 맞지 않습니다.');
    await user.click(within(dialog).getByRole('button', { name: '거절' }));

    await waitFor(() => expect(reason).toHaveAccessibleDescription(SERVER_REASON));
    expect(dialog).toBeInTheDocument();
    expect(reason).toHaveValue('일정이 맞지 않습니다.');
    expect(reason).toHaveFocus();
    expect(screen.queryByText(INVALID_INPUT)).not.toBeInTheDocument();
    expect(listRequests(fetchMock)).toBe(1);
  });

  it('[APP-02] Given ACCEPTED [취소] 모달에서 사유를 넣고 확인, When 400 INVALID_INPUT이고 fieldErrors가 비었음, Then 모달이 열린 채 상단 오류 박스에 "입력값을 확인해 주세요."가 보인다', async () => {
    const user = userEvent.setup();
    enter(applicantsApi({ cancel: failure(400, 'INVALID_INPUT') }));
    const cells = within(await row('최민수'));
    await user.click(cells.getByRole('button', { name: '취소' }));
    const dialog = screen.getByRole('dialog', { name: '수락을 취소할까요?' });
    const reason = within(dialog).getByLabelText('취소 사유');

    await user.type(reason, '작업자가 요청했습니다.');
    await user.click(within(dialog).getByRole('button', { name: '수락 취소' }));

    expect(await within(dialog).findByRole('alert')).toHaveTextContent(INVALID_INPUT);
    expect(dialog).toBeInTheDocument();
    expect(reason).toHaveValue('작업자가 요청했습니다.');
    expect(screen.getAllByText(INVALID_INPUT)).toHaveLength(1);
  });
});

type Cells = BoundFunctions<typeof queries>;

async function openMore(user: UserEvent, cells: Cells): Promise<HTMLElement> {
  const more = cells.getByRole('button', { name: '더보기' });
  await user.click(more);
  const menu = document.getElementById(more.getAttribute('aria-controls') ?? '');
  if (menu === null) {
    throw new Error('더보기 메뉴가 없습니다.');
  }
  return menu;
}

describe('지원자 관리 /my/jobs/:id/applicants 신고', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[RPT-01] Given 지원자 관리 행 메뉴, When 제출, Then 본문에 targetId=applicant.id, applicationId=지원 id, jobPostId=job.id가 있다', async () => {
    const user = userEvent.setup();
    const sent: SentReport[] = [];
    enter(withReportApi(applicantsApi(), sent));
    const cells = within(await row('이영희'));

    const menu = await openMore(user, cells);
    await user.click(within(menu).getByRole('menuitem', { name: '신고하기' }));
    const dialog = within(screen.getByRole('dialog'));
    await user.click(await dialog.findByRole('combobox', { name: '사유 유형' }));
    await user.click(await screen.findByRole('option', { name: '노쇼' }));
    await user.type(dialog.getByLabelText('신고 내용'), REPORT_CONTENT);
    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({
      targetId: 21,
      applicationId: 30,
      jobPostId: 101,
      reasonType: 'NO_SHOW',
      content: REPORT_CONTENT,
    });
  });

  it('[RPT-01] Given 행의 [더보기], When 확인, Then aria-haspopup="menu"이고 열기 전에는 펼쳐지지 않았다', async () => {
    enter(withReportApi(applicantsApi(), []));
    const more = within(await row('이영희')).getByRole('button', { name: '더보기' });

    expect(more).toHaveAttribute('aria-haspopup', 'menu');
    expect(more).toHaveAttribute('aria-expanded', 'false');
  });

  it('[RPT-01] Given 행 메뉴가 열림, When [신고하기] 항목 선택, Then 메뉴가 닫히고 신고 모달이 열린다', async () => {
    const user = userEvent.setup();
    enter(withReportApi(applicantsApi(), []));
    const cells = within(await row('이영희'));
    const more = cells.getByRole('button', { name: '더보기' });

    const menu = await openMore(user, cells);
    expect(more).toHaveAttribute('aria-expanded', 'true');
    expect(menu.closest('li')).toBeNull();
    await user.click(within(menu).getByRole('menuitem', { name: '신고하기' }));

    expect(more).toHaveAttribute('aria-expanded', 'false');
    expect(screen.getByRole('dialog')).toBeVisible();
  });

  it('[RPT-01] Given 행 메뉴가 열림, When Esc, Then 메뉴가 닫히고 트리거에 포커스가 돌아온다', async () => {
    const user = userEvent.setup();
    enter(withReportApi(applicantsApi(), []));
    const cells = within(await row('이영희'));
    const more = cells.getByRole('button', { name: '더보기' });

    const menu = await openMore(user, cells);
    await waitFor(() => expect(menu.contains(document.activeElement)).toBe(true));
    await user.keyboard('{Escape}');

    expect(more).toHaveAttribute('aria-expanded', 'false');
    await waitFor(() => expect(more).toHaveFocus());
  });
});

describe('지원자 관리 /my/jobs/:id/applicants 수락 강조', () => {
  afterEach(() => {
    restoreMotion();
  });

  function acceptingApi(accept: Answer = () => json(200, { ...APPLIED, status: 'ACCEPTED' })) {
    let done = false;
    const handle: ApiHandler = (request) => {
      if (request.method === 'GET' && hasQuery(request.url, '/api/jobs/101/applications')) {
        return Promise.resolve(
          json(
            200,
            page([done ? applicationOf({ ...APPLIED, status: 'ACCEPTED' }) : APPLIED, ACCEPTED]),
          ),
        );
      }
      if (request.method === 'POST' && request.url === '/api/applications/30/accept') {
        const response = accept();
        done = response.ok;
        return Promise.resolve(response);
      }
      return applicantsApi()(request);
    };
    return handle;
  }

  it('[APP-02] Given 수락 성공, When 응답 직후, Then HITSTOP_MS 동안 토스트와 새로고침 없이 그대로이고 지난 뒤 한 번씩 일어난다', async () => {
    stubMotion();
    const clock = controlClock();
    const { client, fetchMock } = enter(acceptingApi());
    const invalidate = vi.spyOn(client, 'invalidateQueries');

    await confirmAccept();

    await waitFor(() => expect(clock.pending('hold')).toBe(1));
    expect(clock.delays('hold')).toEqual([HITSTOP_MS]);
    expect(screen.queryByText('수락했어요')).not.toBeInTheDocument();
    expect(listRequests(fetchMock)).toBe(1);
    expect(invalidate).not.toHaveBeenCalled();
    expect(within(await row('이영희')).getByText('신청')).toBeVisible();

    clock.fire('hold');

    expect(await screen.findByText('수락했어요')).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    expect(screen.getAllByText('수락했어요')).toHaveLength(1);
    expect(invalidate).toHaveBeenCalledTimes(3);
  });

  it('[APP-02] Given 같은 상태의 다른 행이 있음, When 수락 성공, Then 누른 행의 배지만 IMPACT_SCALE로 한 번 커졌다 돌아온다', async () => {
    stubMotion();
    const clock = controlClock();
    enter(acceptingApi());
    await confirmAccept();
    await waitFor(() => expect(clock.pending('hold')).toBe(1));
    expect(pulses).toEqual([]);

    clock.fire('hold');

    await waitFor(() => expect(pulses).toHaveLength(1));
    const target = pulsedElement();
    const acted = await row('이영희');
    const other = await row('최민수');
    expect(pulses[0]?.scale).toBe(IMPACT_SCALE);
    expect(target).toBeInstanceOf(HTMLElement);
    expect(acted).toContainElement(target);
    expect(other).not.toContainElement(target);
    expect(within(target).getByText('수락')).toBeVisible();

    expect(clock.pending('back')).toBe(1);
    expect(clock.delays('back')).toEqual([IMPACT_MS / 2]);
    expect(clock.delays('end')).toEqual([IMPACT_MS]);
    expect(clock.pending('end')).toBe(1);
    clock.fire('back');
    expect(pulses.map((pulse) => pulse.scale)).toEqual([IMPACT_SCALE, 1]);
    expect(sets).toEqual([]);
    clock.fire('end');
    expect(clock.pending('end')).toBe(0);
    expect(clock.pending('back')).toBe(0);
    expect(sets.map((set) => set.scale)).toEqual([1, 1]);
    expect(pulses.map((pulse) => pulse.element)).toEqual([target, target]);
  });

  it('[APP-02] Given prefers-reduced-motion: reduce, When 수락 성공, Then 멈춤과 강조 없이 바로 그린다', async () => {
    stubMotion({ reduced: true });
    const clock = controlClock();
    const { fetchMock } = enter(acceptingApi());

    await confirmAccept();

    expect(await screen.findByText('수락했어요')).toBeVisible();
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    expect(clock.pending('hold')).toBe(0);
    expect(clock.pending('back')).toBe(0);
    expect(clock.pending('end')).toBe(0);
    expect(pulses).toEqual([]);
  });

  it('[APP-02] Given 멈춤 중, When 화면이 사라짐, Then 타이머가 남지 않고 토스트와 무효화는 한 번만 일어난다', async () => {
    stubMotion();
    const clock = controlClock();
    const { client } = enter(acceptingApi());
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    await confirmAccept();
    await waitFor(() => expect(clock.pending('hold')).toBe(1));

    cleanup();

    expect(clock.pending('hold')).toBe(0);
    await waitFor(() => expect(invalidate).toHaveBeenCalledTimes(3));
    expect(clock.pending('back')).toBe(0);
    expect(clock.pending('end')).toBe(0);
    expect(pulses).toEqual([]);
  });

  it('[APP-02] Given 수락이 409 HEADCOUNT_FULL, When 확인, Then 멈춤 없이 바로 오류 토스트를 보이고 강조하지 않는다', async () => {
    stubMotion();
    const clock = controlClock();
    enter(acceptingApi(failure(409, 'HEADCOUNT_FULL')));

    await confirmAccept();

    expect(await screen.findByText(MESSAGES.HEADCOUNT_FULL)).toBeVisible();
    expect(clock.pending('hold')).toBe(0);
    expect(pulses).toEqual([]);
  });

  it('[APP-02] Given 상태 필터가 신청, When 수락으로 행이 목록을 떠남, Then 나중에 [전체]로 바꿔도 그 행을 강조하지 않는다', async () => {
    const user = userEvent.setup();
    stubMotion();
    const clock = controlClock();
    let done = false;
    const inner = acceptingApi();
    enter((request) => {
      if (request.method === 'GET' && hasQuery(request.url, '/api/jobs/101/applications')) {
        const status = new URLSearchParams(request.url.split('?')[1]).get('status');
        const all = [done ? applicationOf({ ...APPLIED, status: 'ACCEPTED' }) : APPLIED, ACCEPTED];
        return Promise.resolve(
          json(200, page(all.filter((item) => status === null || item.status === status))),
        );
      }
      if (request.method === 'POST' && request.url === '/api/applications/30/accept') {
        done = true;
      }
      return inner(request);
    }, '/my/jobs/101/applicants?status=APPLIED');
    await confirmAccept();
    await waitFor(() => expect(clock.pending('hold')).toBe(1));

    clock.fire('hold');

    await waitFor(() => expect(screen.queryByRole('link', { name: '이영희' })).toBeNull());
    expect(pulses).toEqual([]);

    await user.click(screen.getByRole('combobox', { name: '상태' }));
    await user.click(await screen.findByRole('option', { name: '전체' }));

    expect(within(await row('이영희')).getByText('수락')).toBeVisible();
    expect(pulses).toEqual([]);
    expect(clock.pending('back')).toBe(0);
  });
});

describe('지원자 관리 /my/jobs/:id/applicants 좁은 화면', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  async function item(name: string): Promise<HTMLElement> {
    const link = await screen.findByRole('link', { name });
    const li = link.closest('li');
    if (li === null) {
      throw new Error(`${name} 항목이 없습니다.`);
    }
    return li;
  }

  it('[GRD-07] Given 좁은 화면, When 지원자 관리를 그림, Then 표가 없고 공고 제목 목록 항목에 값이 보인다', async () => {
    stubScreen(true);
    enter(applicantsApi());
    await screen.findByRole('list', { name: DETAIL.title });

    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    const applied = within(await item('이영희'));
    expect(applied.getByRole('link', { name: '이영희' })).toHaveAttribute('href', '/members/21');
    expect(applied.getByText('우수')).toBeVisible();
    expect(applied.getByText('신청')).toBeVisible();
    expect(applied.getByText('4.7')).toBeVisible();
    expect(applied.getByText('15번 일함')).toBeVisible();
    expect(applied.getByText('12/10, 12/15')).toBeVisible();

    const accepted = within(await item('최민수'));
    expect(accepted.getByText('출근 체크')).toBeVisible();
    expect(accepted.getByRole('link', { name: '010-0000-0005' })).toHaveAttribute(
      'href',
      'tel:010-0000-0005',
    );
    expect(accepted.getByRole('button', { name: '더보기' })).toBeVisible();
  });

  it('[APP-07] Given 좁은 화면, When 지원자 목록을 그림, Then 답변 기한이 항목에 보인다', async () => {
    stubScreen(true);
    enter(
      applicantsApi({ applicants: [{ ...APPLIED, responseDeadline: '2099-12-20' }, ACCEPTED] }),
    );
    await screen.findByRole('list', { name: DETAIL.title });

    expect(within(await item('이영희')).getByText('12월 20일까지 답해 주세요')).toBeVisible();
    expect(within(await item('최민수')).queryByText('-')).toBeNull();
  });

  it('[APP-02] Given 좁은 화면, APPLIED 지원 둘 중 하나는 마감한 날짜를 고름, When 렌더, Then 그 행의 날짜 옆에 "마감"이 있고 [수락]이 비활성이며 "마감한 날짜가 있어요."가 보이고 다른 행의 [수락]은 활성이다', async () => {
    stubScreen(true);
    const full = {
      ...APPLIED,
      id: 33,
      workDates: ['2099-12-10', '2099-12-12'],
      applicant: { ...APPLIED.applicant, id: 23, name: '정수진' },
    } satisfies components['schemas']['ApplicationItem'];
    enter(applicantsApi({ applicants: [APPLIED, full] }));
    const open = within(await item('이영희'));
    const closed = within(await item('정수진'));

    expect(open.getByText('12/10, 12/15')).toBeVisible();
    expect(open.getByRole('button', { name: '수락' })).not.toHaveAttribute('aria-disabled', 'true');
    expect(open.queryByText('마감한 날짜가 있어요.')).not.toBeInTheDocument();
    expect(closed.getByText('12/10, 12/12 (마감)')).toBeVisible();
    expect(closed.getByRole('button', { name: '수락' })).toHaveAttribute('aria-disabled', 'true');
    expect(closed.getAllByText('마감한 날짜가 있어요.')).toHaveLength(1);
  });

  it('[APP-02] Given 좁은 화면, When APPLIED 항목의 [수락]을 확인, Then 요청과 토스트와 새로고침이 끝난다', async () => {
    stubScreen(true);
    const sent: Sent[] = [];
    const { fetchMock } = enter(applicantsApi({ sent }));
    const user = userEvent.setup();
    await screen.findByRole('list', { name: DETAIL.title });

    await user.click(within(await item('이영희')).getByRole('button', { name: '수락' }));
    const dialog = within(screen.getByRole('alertdialog', { name: '지원을 수락할까요?' }));
    expect(
      dialog.getByText(
        '이영희님을 수락해요. 12/10, 12/15 근무가 확정돼요. 근로계약서는 일을 시작하기 전에 두 분이 직접 작성해 주세요.',
      ),
    ).toBeVisible();
    await user.click(dialog.getByRole('button', { name: '수락' }));

    expect(await screen.findByText('수락했어요')).toBeVisible();
    expect(sent.filter((request) => request.method === 'POST').map((r) => r.url)).toEqual([
      '/api/applications/30/accept',
    ]);
    await waitFor(() => expect(listRequests(fetchMock)).toBe(2));
    expect(detailRequests(fetchMock)).toBeGreaterThanOrEqual(2);
  });

  it('[APP-02] Given 좁은 화면 거절된 지원자, When 항목을 그림, Then 처리 버튼이 없고 더보기 메뉴만 있다', async () => {
    stubScreen(true);
    enter(
      applicantsApi({
        applicants: [
          {
            ...APPLIED,
            status: 'REJECTED',
            applicant: { ...APPLIED.applicant, name: '박철수' },
          },
        ],
      }),
    );
    await screen.findByRole('list', { name: DETAIL.title });
    const rejected = within(await item('박철수'));

    for (const name of ['수락', '거절', '취소']) {
      expect(rejected.queryByRole('button', { name })).not.toBeInTheDocument();
    }
    expect(rejected.queryByRole('link', { name: '출근 체크' })).not.toBeInTheDocument();
    expect(rejected.getByRole('button', { name: '더보기' })).toBeVisible();
  });

  it('[APP-02] Given 넓은 화면, When 지원자 관리를 그림, Then 좁은 화면과 같은 목록이다', async () => {
    stubScreen(false);
    enter(applicantsApi());
    await row('이영희');

    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    expect(screen.getByRole('list', { name: DETAIL.title })).toBeVisible();
  });
});

describe('지원자 관리 /my/jobs/:id/applicants 다시 받기 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[APP-02] Given 받은 지원자 목록, When 다시 받기가 503, Then 그대로 남고 새로 받지 못했다는 안내가 보인다', async () => {
    const rendered = enter(applicantsApi());
    await row('이영희');

    await failRefetch(rendered);

    await waitFor(() => expect(refetchNotices()).toHaveLength(2));
    expect(await row('이영희')).toBeVisible();
  });
});
